// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using System.Security.Cryptography;
using Microsoft.EntityFrameworkCore;
using OpControl.Parental.Contracts;
using OpControl.Parental.Server.Data;
using SkiaSharp;

namespace OpControl.Parental.Server.Services;

/// <summary>Files for processed TV pictures: one folder per family, content-addressed WebP files.</summary>
public sealed class TvPictureStore
{
    private readonly string _root;

    public TvPictureStore(IConfiguration configuration)
    {
        var configured = configuration["TvPictures:Path"];
        // Servers update by themselves without a new compose file, so the default has to be a folder that
        // already survives an update: a subfolder of the releases storage. Only files directly in the
        // releases folder are ever offered for download, never this subfolder.
        var releases = configuration["Releases:Path"];
        _root = !string.IsNullOrWhiteSpace(configured) ? configured
            : !string.IsNullOrWhiteSpace(releases) ? Path.Combine(releases, "tv-pictures")
            : Path.Combine(AppContext.BaseDirectory, "data", "tv-pictures");
    }

    public string Root => _root;

    public string PathFor(Guid familyId, string hash) =>
        Path.Combine(_root, familyId.ToString("N"), hash.ToLowerInvariant() + ".webp");

    public async Task<string> SaveAsync(Guid familyId, string hash, byte[] bytes, CancellationToken ct = default)
    {
        var path = PathFor(familyId, hash);
        Directory.CreateDirectory(Path.GetDirectoryName(path)!);
        var temp = path + ".tmp";
        await File.WriteAllBytesAsync(temp, bytes, ct);
        File.Move(temp, path, overwrite: true);
        return path;
    }

    public Task<byte[]?> ReadAsync(Guid familyId, string hash, CancellationToken ct = default)
    {
        var path = PathFor(familyId, hash);
        return File.Exists(path) ? ReadAllAsync(path, ct) : Task.FromResult<byte[]?>(null);
    }

    public void DeleteFile(Guid familyId, string hash)
    {
        try
        {
            var path = PathFor(familyId, hash);
            if (File.Exists(path)) File.Delete(path);
        }
        catch { }
    }

    public void DeleteFamily(Guid familyId)
    {
        try
        {
            var directory = Path.Combine(_root, familyId.ToString("N"));
            if (Directory.Exists(directory)) Directory.Delete(directory, recursive: true);
        }
        catch { }
    }

    private static async Task<byte[]?> ReadAllAsync(string path, CancellationToken ct)
    {
        try
        {
            using var stream = new FileStream(path, FileMode.Open, FileAccess.Read, FileShare.Read);
            using var memory = new MemoryStream();
            await stream.CopyToAsync(memory, ct);
            return memory.ToArray();
        }
        catch { return null; }
    }
}

public sealed class TvPictureException(string message) : Exception(message);

/// <summary>Validates, crops, re-encodes and stores TV pictures, stripping metadata.</summary>
public sealed class TvPictureService
{
    private readonly ParentalDbContext _db;
    private readonly TvPictureStore _store;
    private readonly ILogger<TvPictureService> _logger;

    public TvPictureService(ParentalDbContext db, TvPictureStore store, ILogger<TvPictureService> logger)
    {
        _db = db;
        _store = store;
        _logger = logger;
    }

    public static (byte[] Webp, int Width, int Height, string Hash) Process(byte[] input, string kind)
    {
        if (input.Length == 0) throw new TvPictureException(AppText.Get("Error.TvPictureInvalid"));
        if (input.Length > TvHomeConfigLimits.MaxPictureBytes) throw new TvPictureException(AppText.Get("Error.TvPictureTooLarge"));
        using var encoded = SKData.CreateCopy(input);
        using var codec = SKCodec.Create(encoded);
        if (codec is null) throw new TvPictureException(AppText.Get("Error.TvPictureInvalid"));
        if (codec.EncodedFormat is not (SKEncodedImageFormat.Jpeg or SKEncodedImageFormat.Png or SKEncodedImageFormat.Webp))
            throw new TvPictureException(AppText.Get("Error.TvPictureFormat"));
        var info = codec.Info;
        if (info.Width <= 0 || info.Height <= 0 || info.Width > 10_000 || info.Height > 10_000
            || (long)info.Width * info.Height > TvHomeConfigLimits.MaxPicturePixels)
            throw new TvPictureException(AppText.Get("Error.TvPicturePixels"));
        using var bitmap = SKBitmap.Decode(input);
        if (bitmap is null || bitmap.Width <= 0 || bitmap.Height <= 0)
            throw new TvPictureException(AppText.Get("Error.TvPictureInvalid"));
        var targetWidth = kind == "background" ? TvHomeConfigLimits.BackgroundWidth : TvHomeConfigLimits.AppPictureWidth;
        var targetHeight = kind == "background" ? TvHomeConfigLimits.BackgroundHeight : TvHomeConfigLimits.AppPictureHeight;
        using var surface = new SKBitmap(targetWidth, targetHeight, SKColorType.Rgba8888, SKAlphaType.Premul);
        using (var canvas = new SKCanvas(surface))
        {
            var scale = Math.Max((float)targetWidth / bitmap.Width, (float)targetHeight / bitmap.Height);
            var drawWidth = bitmap.Width * scale;
            var drawHeight = bitmap.Height * scale;
            var left = (targetWidth - drawWidth) / 2f;
            var top = (targetHeight - drawHeight) / 2f;
            using var paint = new SKPaint { IsAntialias = true, FilterQuality = SKFilterQuality.High };
            canvas.DrawBitmap(bitmap, new SKRect(left, top, left + drawWidth, top + drawHeight), paint);
        }
        using var image = SKImage.FromBitmap(surface);
        using var data = image.Encode(SKEncodedImageFormat.Webp, 82);
        if (data is null) throw new TvPictureException(AppText.Get("Error.TvPictureInvalid"));
        var webp = data.ToArray();
        var hash = Convert.ToHexString(SHA256.HashData(webp)).ToLowerInvariant();
        return (webp, targetWidth, targetHeight, hash);
    }

    public async Task<TvPicture> UploadAsync(Device device, Stream content, string kind, Guid? parentId, CancellationToken ct = default)
    {
        if (kind is not ("app" or "background")) throw new TvPictureException(AppText.Get("Error.TvPictureInvalid"));
        var buffer = new MemoryStream();
        var chunk = new byte[64 * 1024];
        int read;
        while ((read = await content.ReadAsync(chunk, ct)) > 0)
        {
            if (buffer.Length + read > TvHomeConfigLimits.MaxPictureBytes)
                throw new TvPictureException(AppText.Get("Error.TvPictureTooLarge"));
            buffer.Write(chunk, 0, read);
        }
        var (webp, width, height, hash) = Process(buffer.ToArray(), kind);
        var existing = await _db.TvPictures.FirstOrDefaultAsync(p => p.DeviceId == device.Id && p.Hash == hash, ct);
        if (existing is not null)
        {
            await _store.SaveAsync(device.FamilyId, hash, webp, ct);
            return existing;
        }
        var count = await _db.TvPictures.CountAsync(p => p.DeviceId == device.Id && p.FamilyId == device.FamilyId, ct);
        if (count >= TvHomeConfigLimits.MaxPicturesPerTv)
            throw new TvPictureException(AppText.Get("Error.TvPictureLimit"));
        await _store.SaveAsync(device.FamilyId, hash, webp, ct);
        var row = new TvPicture
        {
            FamilyId = device.FamilyId,
            ChildId = device.ChildId,
            DeviceId = device.Id,
            Kind = kind,
            Hash = hash,
            Width = width,
            Height = height,
            Bytes = webp.Length,
            UploadedByParentId = parentId,
            CreatedUtc = DateTime.UtcNow
        };
        _db.TvPictures.Add(row);
        await _db.SaveChangesAsync(ct);
        _logger.LogInformation("TV picture {Hash} ({Bytes} bytes) uploaded for device {DeviceId}", hash, webp.Length, device.Id);
        return row;
    }

    public async Task<byte[]?> ReadForDeviceAsync(Device device, string hash, CancellationToken ct = default)
    {
        if (!TvHomeConfigDocument.IsHash(hash)) return null;
        var normalized = hash.ToLowerInvariant();
        var belongs = await _db.TvPictures.AsNoTracking().AnyAsync(p => p.Hash == normalized
            && p.FamilyId == device.FamilyId && p.DeviceId == device.Id && p.ChildId == device.ChildId, ct);
        if (!belongs) return null;
        return await _store.ReadAsync(device.FamilyId, normalized, ct);
    }

    public async Task<byte[]?> ReadForParentAsync(Guid familyId, Guid deviceId, string hash, CancellationToken ct = default)
    {
        if (!TvHomeConfigDocument.IsHash(hash)) return null;
        var normalized = hash.ToLowerInvariant();
        var belongs = await _db.TvPictures.AsNoTracking().AnyAsync(p => p.Hash == normalized
            && p.FamilyId == familyId && p.DeviceId == deviceId, ct);
        if (!belongs) return null;
        return await _store.ReadAsync(familyId, normalized, ct);
    }

    /// <summary>Removes pictures of the TV no longer used by the saved layout, and files no row points to.</summary>
    public async Task CleanupUnusedAsync(Device device, IReadOnlyCollection<string> usedHashes, CancellationToken ct = default)
    {
        var used = usedHashes.Select(h => h.ToLowerInvariant()).ToHashSet(StringComparer.OrdinalIgnoreCase);
        var rows = await _db.TvPictures.Where(p => p.FamilyId == device.FamilyId && p.DeviceId == device.Id).ToListAsync(ct);
        if (rows.Count == 0) return;
        var removed = rows.Where(r => !used.Contains(r.Hash)).ToList();
        if (removed.Count == 0) return;
        _db.TvPictures.RemoveRange(removed);
        await _db.SaveChangesAsync(ct);
        foreach (var row in removed)
        {
            var stillUsed = await _db.TvPictures.AsNoTracking()
                .AnyAsync(p => p.FamilyId == row.FamilyId && p.Hash == row.Hash, ct);
            if (!stillUsed) _store.DeleteFile(row.FamilyId, row.Hash);
        }
    }

    public async Task DeleteDevicePicturesAsync(Guid familyId, Guid deviceId, CancellationToken ct = default)
    {
        var rows = await _db.TvPictures.Where(p => p.FamilyId == familyId && p.DeviceId == deviceId).ToListAsync(ct);
        if (rows.Count == 0) return;
        _db.TvPictures.RemoveRange(rows);
        await _db.SaveChangesAsync(ct);
        foreach (var row in rows)
        {
            var stillUsed = await _db.TvPictures.AsNoTracking()
                .AnyAsync(p => p.FamilyId == row.FamilyId && p.Hash == row.Hash, ct);
            if (!stillUsed) _store.DeleteFile(row.FamilyId, row.Hash);
        }
    }

    public async Task DeleteFamilyPicturesAsync(Guid familyId, CancellationToken ct = default)
    {
        var rows = await _db.TvPictures.Where(p => p.FamilyId == familyId).ToListAsync(ct);
        if (rows.Count > 0)
        {
            _db.TvPictures.RemoveRange(rows);
            await _db.SaveChangesAsync(ct);
        }
        _store.DeleteFamily(familyId);
    }
}
