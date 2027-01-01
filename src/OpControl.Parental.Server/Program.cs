// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using System.Globalization;
using System.Net.WebSockets;
using System.Security.Claims;
using System.Text.Json;
using System.Text.Json.Serialization;
using System.Threading.RateLimiting;
using Microsoft.AspNetCore.Antiforgery;
using Microsoft.AspNetCore.Authentication;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.DataProtection;
using Microsoft.AspNetCore.HttpOverrides;
using Microsoft.AspNetCore.Identity;
using Microsoft.AspNetCore.RateLimiting;
using Microsoft.EntityFrameworkCore;
using OpControl.Parental.Contracts;
using OpControl.Parental.Server.Auth;
using OpControl.Parental.Server.Components;
using OpControl.Parental.Server.Data;
using OpControl.Parental.Server.Hubs;
using OpControl.Parental.Server.Services;
using OpControl.Parental.Server.Services.Luna;

if (args.Length > 0 && string.Equals(args[0], "luna-operator", StringComparison.OrdinalIgnoreCase))
{
    Environment.ExitCode = await LunaOperatorCli.RunAsync(args.Skip(1).ToArray());
    return;
}

var builder = WebApplication.CreateBuilder(args);

var lunaFakeMode = builder.Configuration.GetValue<bool>(LunaFakeMode.ConfigurationKey);
var lunaSeedDemo = builder.Configuration.GetValue<bool>(LunaFakeMode.SeedConfigurationKey);
LunaFakeMode.EnsureSeedAllowed(builder.Environment, lunaFakeMode, lunaSeedDemo);

var connectionString = builder.Configuration.GetConnectionString("Default")
    ?? "Host=localhost;Database=parental;Username=parental;Password=parental";

builder.Services.AddDbContext<ParentalDbContext>(options =>
    options.UseNpgsql(connectionString, npgsql => npgsql.EnableRetryOnFailure(5)));

builder.Services
    .AddIdentity<ParentUser, IdentityRole<Guid>>(options =>
    {
        options.User.RequireUniqueEmail = true;
        options.SignIn.RequireConfirmedAccount = false;
        options.Password.RequiredLength = 8;
        options.Password.RequireDigit = true;
        options.Password.RequireUppercase = true;
        options.Password.RequireLowercase = true;
        options.Password.RequireNonAlphanumeric = false;
        options.Lockout.MaxFailedAccessAttempts = 10;
    })
    .AddEntityFrameworkStores<ParentalDbContext>()
    .AddDefaultTokenProviders();

builder.Services.AddScoped<IUserClaimsPrincipalFactory<ParentUser>, ParentUserClaimsPrincipalFactory>();
builder.Services.AddAuthentication()
    .AddScheme<AuthenticationSchemeOptions, DeviceTokenAuthenticationHandler>(DeviceTokenAuthenticationHandler.SchemeName, null)
    .AddScheme<AuthenticationSchemeOptions, LunaTokenAuthenticationHandler>(LunaTokenAuthenticationHandler.SchemeName, null);
builder.Services.Configure<SecurityStampValidatorOptions>(options => options.ValidationInterval = TimeSpan.Zero);

builder.Services.ConfigureApplicationCookie(options =>
{
    options.LoginPath = "/login";
    options.AccessDeniedPath = "/login";
    options.Cookie.Name = "ocp.auth";
    options.Cookie.HttpOnly = true;
    options.Cookie.SameSite = SameSiteMode.Lax;
    options.Cookie.SecurePolicy = CookieSecurePolicy.SameAsRequest;
    options.ExpireTimeSpan = TimeSpan.FromDays(30);
    options.SlidingExpiration = true;
});

builder.Services.ConfigureHttpJsonOptions(options => options.SerializerOptions.Converters.Add(new JsonStringEnumConverter()));
builder.Services.AddAuthorization(options => options.AddParentalPolicies());
builder.Services.AddCascadingAuthenticationState();
builder.Services.AddRazorPages();
builder.Services.AddRazorComponents().AddInteractiveServerComponents();
builder.Services.AddSignalR(options =>
{
    options.KeepAliveInterval = TimeSpan.FromSeconds(15);
    options.ClientTimeoutInterval = TimeSpan.FromSeconds(60);
    options.EnableDetailedErrors = true;
});
builder.Services.AddAntiforgery(options =>
{
    options.HeaderName = "RequestVerificationToken";
    options.Cookie.Name = "ocp.af";
    options.Cookie.SecurePolicy = CookieSecurePolicy.SameAsRequest;
});
builder.Services.AddRateLimiter(options =>
{
    options.AddFixedWindowLimiter("enroll", limiter =>
    {
        limiter.PermitLimit = 30;
        limiter.Window = TimeSpan.FromMinutes(1);
        limiter.QueueLimit = 0;
    });
    options.AddFixedWindowLimiter("invite", limiter =>
    {
        limiter.PermitLimit = 20;
        limiter.Window = TimeSpan.FromMinutes(1);
        limiter.QueueLimit = 0;
    });
    options.AddFixedWindowLimiter("signin", limiter =>
    {
        limiter.PermitLimit = 30;
        limiter.Window = TimeSpan.FromMinutes(1);
        limiter.QueueLimit = 0;
    });
    options.AddFixedWindowLimiter("remote", limiter =>
    {
        limiter.PermitLimit = 10;
        limiter.Window = TimeSpan.FromMinutes(1);
        limiter.QueueLimit = 0;
    });
    options.AddFixedWindowLimiter("messages", limiter =>
    {
        limiter.PermitLimit = 30;
        limiter.Window = TimeSpan.FromMinutes(1);
        limiter.QueueLimit = 0;
    });
    options.AddPolicy("luna", context =>
    {
        var child = context.User.FindFirstValue(ParentalClaims.ChildId)
            ?? context.Connection.RemoteIpAddress?.ToString() ?? "anonymous";
        return RateLimitPartition.GetFixedWindowLimiter(child, _ => new FixedWindowRateLimiterOptions
        {
            PermitLimit = 10,
            Window = TimeSpan.FromMinutes(1),
            QueueLimit = 0
        });
    });
});
builder.Services.Configure<ForwardedHeadersOptions>(options =>
{
    options.ForwardedHeaders = ForwardedHeaders.XForwardedFor | ForwardedHeaders.XForwardedProto;
});

var dataProtection = builder.Services.AddDataProtection();
var dataProtectionPath = builder.Configuration["DataProtection:Path"];
if (!string.IsNullOrWhiteSpace(dataProtectionPath))
{
    Directory.CreateDirectory(dataProtectionPath);
    dataProtection.PersistKeysToFileSystem(new DirectoryInfo(dataProtectionPath));
}

builder.Services.AddMemoryCache();
builder.Services.AddHttpContextAccessor();
builder.Services.AddLocalization();
builder.Services.Configure<BrandOptions>(builder.Configuration.GetSection("Branding"));
builder.Services.AddSingleton<BuildInfo>();
builder.Services.AddSingleton<LoginThrottle>();
builder.Services.Configure<EmailOptions>(builder.Configuration.GetSection("Email"));
builder.Services.AddScoped<EmailRenderer>();
builder.Services.AddScoped<EmailSender>();
builder.Services.AddScoped<LanguageService>();
builder.Services.AddScoped<InvitationService>();
builder.Services.AddScoped<ServerAdminService>();
builder.Services.AddScoped<TeamService>();
builder.Services.AddScoped<SiteReviewService>();
builder.Services.AddScoped<ParentPreferenceService>();
builder.Services.AddSingleton<ChildSelectionStore>();
builder.Services.AddScoped<RemoteSessionService>();
builder.Services.AddSingleton<RemoteSessionRegistry>();
builder.Services.AddHostedService<RemoteSessionSweeper>();
builder.Services.AddHttpClient("sitereview", client =>
{
    client.Timeout = TimeSpan.FromSeconds(6);
    client.DefaultRequestHeaders.UserAgent.ParseAdd("OpControlParentalSiteReview/1.0");
}).ConfigurePrimaryHttpMessageHandler(() => new HttpClientHandler
{
    AllowAutoRedirect = false,
    UseCookies = false,
    AutomaticDecompression = System.Net.DecompressionMethods.All
});
builder.Services.AddScoped<CameraConsentService>();
builder.Services.AddScoped<FamilyScope>();
builder.Services.AddScoped<DeviceAuthService>();
builder.Services.AddScoped<EnrollmentService>();
builder.Services.AddScoped<InstallService>();
builder.Services.AddScoped<UpdateService>();
builder.Services.AddScoped<LockService>();
builder.Services.AddScoped<RuleService>();
builder.Services.AddScoped<FamilyMembersService>();
builder.Services.AddScoped<TvPictureStore>();
builder.Services.AddScoped<TvPictureService>();
builder.Services.AddScoped<TvConfigService>();
builder.Services.AddScoped<TvAppsService>();
builder.Services.AddScoped<UsageService>();
builder.Services.AddScoped<AlertService>();
builder.Services.AddSingleton<OpControl.Parental.Server.Services.Push.PushQueue>();
builder.Services.AddScoped<OpControl.Parental.Server.Services.Push.PushService>();
builder.Services.AddHostedService<OpControl.Parental.Server.Services.Push.PushDispatcher>();
builder.Services.AddHttpClient("webpush", client => client.Timeout = TimeSpan.FromSeconds(15));
builder.Services.AddScoped<MessageService>();
builder.Services.AddScoped<QuickChatService>();
builder.Services.AddSingleton<MoreTimeAnswerGate>();
builder.Services.AddScoped<ChildSummaryService>();
builder.Services.AddScoped<LunaTokenService>();
var lunaStaging = LunaStagingOptions.FromConfiguration(builder.Configuration);
builder.Services.AddSingleton(lunaStaging);
builder.Services.AddSingleton<LunaStagingOperator>();
if (lunaFakeMode)
{
    builder.Services.AddSingleton<ILunaProviderFactory, FakeLunaProviderFactory>();
    builder.Services.AddSingleton<ILunaZdrCatalog, FakeLunaZdrCatalog>();
}
else
{
    builder.Services.AddScoped<ILunaProviderFactory, LunaProviderFactory>();
    builder.Services.AddScoped<ILunaZdrCatalog, OpenRouterZdrCatalog>();
}
builder.Services.AddScoped<LunaSettingsService>();
builder.Services.AddScoped<LunaUsageStore>();
builder.Services.AddScoped<LunaWebSearchGuard>();
builder.Services.AddSingleton<LunaActivityStore>();
builder.Services.AddScoped<LunaChatService>();
builder.Services.AddScoped<LunaGameService>();
builder.Services.AddScoped<LunaParentService>();
builder.Services.AddHostedService<LunaTokenSweeper>();
builder.Services.AddHttpClient("luna", client => client.Timeout = TimeSpan.FromSeconds(75));
builder.Services.AddHttpClient();
builder.Services.AddSingleton<DashboardEventBus>();
builder.Services.AddSingleton<ReleaseCatalog>();
builder.Services.AddSingleton<SetupTokenService>();
builder.Services.AddSingleton<PendingSetupStore>();
builder.Services.AddSingleton<BakedReleaseService>();
builder.Services.AddScoped<ServerUpdateService>();
builder.Services.AddSingleton<DevicePresenceService>();
builder.Services.AddSingleton<DeviceWarningEvaluator>();
builder.Services.AddSingleton<DeviceMetricsFocusService>();
builder.Services.AddScoped<DeviceMetricsService>();
builder.Services.AddScoped<DevicePowerService>();
builder.Services.AddHostedService<DevicePowerSweeper>();
builder.Services.AddSingleton<LocationRateLimiter>();
builder.Services.AddScoped<LocationService>();
builder.Services.AddHostedService<LocationRetentionService>();
builder.Services.AddHostedService<LocationCommandSweeper>();
builder.Services.AddHostedService<LockExpiryService>();
builder.Services.AddHostedService<DeviceLockExpiryService>();
builder.Services.AddHostedService<CategoryRefreshService>();
builder.Services.AddHostedService<ScheduleTransitionService>();
builder.Services.AddHostedService<UsageLimitService>();
builder.Services.AddHostedService<UpdateCheckerService>();

var app = builder.Build();

app.UseForwardedHeaders();

if (app.Configuration.GetValue("Database:Migrate", true))
{
    using var scope = app.Services.CreateScope();
    var db = scope.ServiceProvider.GetRequiredService<ParentalDbContext>();
    var logger = scope.ServiceProvider.GetRequiredService<ILogger<Program>>();
    for (var attempt = 1; attempt <= 30; attempt++)
    {
        try
        {
            await db.Database.MigrateAsync();
            break;
        }
        catch (Exception ex) when (attempt < 30)
        {
            logger.LogWarning(ex, "Database migration attempt {Attempt} failed; retrying", attempt);
            await Task.Delay(TimeSpan.FromSeconds(2));
        }
    }
}

app.Services.GetRequiredService<BakedReleaseService>().EnsureCopied();

if (lunaSeedDemo)
{
    await LunaDemoSeeder.SeedAsync(app.Services);
}

{
    using var setupScope = app.Services.CreateScope();
    var setupDb = setupScope.ServiceProvider.GetRequiredService<ParentalDbContext>();
    var setupLogger = setupScope.ServiceProvider.GetRequiredService<ILogger<Program>>();
    var storedBaseUrl = await setupDb.ServerSettings.AsNoTracking()
        .Select(s => s.PublicBaseUrl).FirstOrDefaultAsync();
    if (!string.IsNullOrWhiteSpace(storedBaseUrl)) EmailRenderer.DatabaseBaseUrl = storedBaseUrl.TrimEnd('/');
    var hasServerAdmin = await setupDb.Users.AnyAsync(u => u.IsServerAdmin);
    if (!hasServerAdmin)
    {
        var setupToken = app.Services.GetRequiredService<SetupTokenService>();
        setupLogger.LogWarning("FIRST-RUN SETUP: no server administrator exists. Open /setup and enter this one-time token: {Token}", setupToken.Token);
    }
}

if (args.Any(a => string.Equals(a, "--set-server-smtp-stdin", StringComparison.OrdinalIgnoreCase)))
{
    using var scope = app.Services.CreateScope();
    var email = scope.ServiceProvider.GetRequiredService<EmailSender>();
    var smtp = await System.Text.Json.JsonSerializer.DeserializeAsync<ServerSmtpRequest>(Console.OpenStandardInput(),
        new System.Text.Json.JsonSerializerOptions { PropertyNameCaseInsensitive = true });
    if (smtp is null)
    {
        Console.Error.WriteLine("No SMTP settings were provided on stdin.");
        Environment.ExitCode = 1;
        return;
    }
    await email.SaveSettingsAsync(smtp.Host, smtp.Port, smtp.UseSsl, smtp.Username, smtp.Password, smtp.FromAddress, smtp.FromName);
    Console.WriteLine("Server SMTP settings saved.");
    return;
}

var adminEmailArgument = GetArgument(args, "--set-server-admin");
if (!string.IsNullOrWhiteSpace(adminEmailArgument))
{
    using var scope = app.Services.CreateScope();
    var db = scope.ServiceProvider.GetRequiredService<ParentalDbContext>();
    var email = adminEmailArgument.Trim();
    var user = await db.Users.FirstOrDefaultAsync(u => u.Email != null && u.Email.ToLower() == email.ToLower());
    if (user is null)
    {
        Console.Error.WriteLine($"No parent account found for {email}.");
        Environment.ExitCode = 1;
        return;
    }
    user.IsServerAdmin = true;
    await db.SaveChangesAsync();
    Console.WriteLine($"Server administrator granted to {user.Email} ({user.DisplayName}).");
    return;
}

var dumpEmailPreviews = GetArgument(args, "--dump-email-previews");
if (!string.IsNullOrWhiteSpace(dumpEmailPreviews))
{
    using var scope = app.Services.CreateScope();
    var renderer = scope.ServiceProvider.GetRequiredService<EmailRenderer>();
    var directory = Path.GetFullPath(dumpEmailPreviews);
    Directory.CreateDirectory(directory);
    foreach (var kind in Enum.GetValues<EmailTemplateKind>())
    {
        foreach (var language in new[] { AppCulture.English, AppCulture.Spanish })
        {
            var rendered = renderer.RenderSample(kind, language);
            var prefix = $"{kind}-{language}";
            await File.WriteAllTextAsync(Path.Combine(directory, prefix + ".subject.txt"), rendered.Subject);
            await File.WriteAllTextAsync(Path.Combine(directory, prefix + ".html"), rendered.HtmlBody);
            await File.WriteAllTextAsync(Path.Combine(directory, prefix + ".txt"), rendered.TextBody);
        }
    }
    Console.WriteLine($"Wrote email previews to {directory}.");
    return;
}

var sendEmailPreview = GetArgument(args, "--send-email-preview");
if (!string.IsNullOrWhiteSpace(sendEmailPreview))
{
    using var scope = app.Services.CreateScope();
    var renderer = scope.ServiceProvider.GetRequiredService<EmailRenderer>();
    var sender = scope.ServiceProvider.GetRequiredService<EmailSender>();
    var failed = 0;
    foreach (var kind in Enum.GetValues<EmailTemplateKind>())
    {
        foreach (var language in new[] { AppCulture.English, AppCulture.Spanish })
        {
            var rendered = renderer.RenderSample(kind, language);
            var (sent, error) = await sender.SendAsync(new EmailOutgoing(sendEmailPreview, rendered));
            Console.WriteLine($"{kind} {language}: {(sent ? "sent" : "failed")}{(error is null ? "" : " - " + error)}");
            if (!sent) failed++;
        }
    }
    Environment.ExitCode = failed == 0 ? 0 : 1;
    return;
}

var sendInviteTest = GetArgument(args, "--send-invite-test");
if (!string.IsNullOrWhiteSpace(sendInviteTest))
{
    using var scope = app.Services.CreateScope();
    var db = scope.ServiceProvider.GetRequiredService<ParentalDbContext>();
    var invites = scope.ServiceProvider.GetRequiredService<InvitationService>();
    var adminId = await db.Users.Where(u => u.IsServerAdmin).Select(u => u.Id).FirstOrDefaultAsync();
    if (adminId == Guid.Empty)
    {
        Console.Error.WriteLine("No server administrator account was found.");
        Environment.ExitCode = 1;
        return;
    }
    try
    {
        var created = await invites.CreateFamilyInviteAsync(adminId, sendInviteTest, null);
        Console.WriteLine($"Invitation {created.Id}: emailSent={created.EmailSent}; link={created.Link}");
    }
    catch (Exception ex)
    {
        Console.Error.WriteLine(ex.Message);
        Environment.ExitCode = 1;
    }
    return;
}

app.UseWebSockets(new WebSocketOptions { KeepAliveInterval = TimeSpan.FromSeconds(20) });
app.UseStaticFiles();
app.UseRouting();
app.UseAuthentication();
app.Use(async (context, next) =>
{
    var cookie = context.Request.Cookies[AppCulture.CookieName];
    string language;
    if (AppCulture.IsSupported(cookie))
        language = AppCulture.Normalize(cookie);
    else if (context.User.Identity?.IsAuthenticated == true && context.User.FindFirstValue(ParentalClaims.PreferredLanguage) is { Length: > 0 } preferred)
        language = AppCulture.Normalize(preferred);
    else
        language = AppCulture.FromAcceptLanguage(context.Request.Headers.AcceptLanguage);
    var culture = AppCulture.Culture(language);
    CultureInfo.CurrentCulture = culture;
    CultureInfo.CurrentUICulture = culture;
    await next();
});
app.Use(async (context, next) =>
{
    if (context.User.Identity?.IsAuthenticated == true
        && context.User.FindFirstValue("device_id") is null
        && context.Request.Path.StartsWithSegments("/invite") == false
        && context.Request.Path.StartsWithSegments("/css") == false
        && context.Request.Path.StartsWithSegments("/js") == false
        && context.Request.Path.StartsWithSegments("/brand") == false
        && context.Request.Path.StartsWithSegments("/_framework") == false
        && context.Request.Path.StartsWithSegments("/_blazor") == false
        && context.Request.Path.StartsWithSegments("/health") == false
        && context.Request.Path.StartsWithSegments("/version") == false)
    {
        var db = context.RequestServices.GetRequiredService<ParentalDbContext>();
        var idValue = context.User.FindFirstValue(ClaimTypes.NameIdentifier);
        if (!Guid.TryParse(idValue, out var parentId))
        {
            await context.SignOutAsync();
            context.Response.Redirect("/login");
            return;
        }
        var parent = await db.Users.AsNoTracking().FirstOrDefaultAsync(u => u.Id == parentId);
        if (parent is null)
        {
            await context.SignOutAsync();
            context.Response.Redirect("/login");
            return;
        }
        var familyStatus = await db.Families.AsNoTracking()
            .Where(f => f.Id == parent.FamilyId)
            .Select(f => (FamilyStatus?)f.Status)
            .FirstOrDefaultAsync();
        if (familyStatus is null || familyStatus == FamilyStatus.Suspended)
        {
            await context.SignOutAsync();
            context.Response.Redirect("/login?error=suspended");
            return;
        }

        var refreshed = ParentClaimsRefresher.RefreshIfNeeded(context.User, parent);
        if (refreshed is not null)
        {
            await context.SignInAsync(IdentityConstants.ApplicationScheme, refreshed,
                new AuthenticationProperties { IsPersistent = true, ExpiresUtc = DateTimeOffset.UtcNow.AddDays(30) });
            context.User = refreshed;
        }
    }
    await next();
});
app.Use(async (context, next) =>
{
    if (context.User.Identity?.IsAuthenticated == true
        && context.User.FindFirstValue("device_id") is null
        && Guid.TryParse(context.User.FindFirstValue("family_id"), out var familyId)
        && Guid.TryParse(context.User.FindFirstValue(ClaimTypes.NameIdentifier), out var parentId)
        && Guid.TryParse(context.Request.Cookies[ChildSelection.CookieName], out var childId))
    {
        context.RequestServices.GetRequiredService<ChildSelectionStore>().Set(familyId, parentId, childId);
    }
    await next();
});
app.UseAuthorization();
app.Use(async (context, next) =>
{
    try
    {
        await next();
    }
    catch (PermissionDeniedException ex)
    {
        if (context.Response.HasStarted) throw;
        context.Response.Clear();
        context.Response.StatusCode = StatusCodes.Status403Forbidden;
        await context.Response.WriteAsJsonAsync(new { error = ex.Message });
    }
    catch (InvalidOperationException ex) when (context.Request.Path.StartsWithSegments("/api"))
    {
        if (context.Response.HasStarted) throw;
        context.Response.Clear();
        context.Response.StatusCode = StatusCodes.Status400BadRequest;
        await context.Response.WriteAsJsonAsync(new { error = ex.Message });
    }
});
app.UseRateLimiter();
app.UseAntiforgery();

app.MapGet("/language/{lang}", async (string lang, HttpContext context, LanguageService languages, string? returnUrl) =>
{
    var language = AppCulture.Normalize(lang);
    // The header switch is the parent's own language: save it to the profile, not just this browser.
    if (context.User.Identity?.IsAuthenticated == true
        && Guid.TryParse(context.User.FindFirstValue(ClaimTypes.NameIdentifier), out var parentId))
        await languages.SetParentLanguageAsync(parentId, language, context.RequestAborted);
    context.Response.Cookies.Append(AppCulture.CookieName, language, new CookieOptions
    {
        HttpOnly = false,
        IsEssential = true,
        SameSite = SameSiteMode.Lax,
        Secure = context.Request.IsHttps,
        Expires = DateTimeOffset.UtcNow.AddDays(365)
    });
    var target = !string.IsNullOrWhiteSpace(returnUrl) && returnUrl.StartsWith('/') && !returnUrl.StartsWith("//")
        ? returnUrl
        : "/";
    return Results.Redirect(target);
}).AllowAnonymous();

app.MapGet("/child", async (string? child, string? returnUrl, HttpContext context, ParentalDbContext db) =>
{
    if (context.User.Identity?.IsAuthenticated != true) return Results.Redirect("/login");
    if (!Guid.TryParse(context.User.FindFirstValue("family_id"), out var familyId)) return Results.Redirect("/");
    if (Guid.TryParse(child, out var childId)
        && await db.Children.AnyAsync(c => c.Id == childId && c.FamilyId == familyId))
    {
        if (Guid.TryParse(context.User.FindFirstValue(ClaimTypes.NameIdentifier), out var parentId))
            context.RequestServices.GetRequiredService<ChildSelectionStore>().Set(familyId, parentId, childId);
        context.Response.Cookies.Append(ChildSelection.CookieName, childId.ToString(), new CookieOptions
        {
            HttpOnly = false,
            IsEssential = true,
            SameSite = SameSiteMode.Lax,
            Secure = context.Request.IsHttps,
            Expires = DateTimeOffset.UtcNow.AddYears(1)
        });
    }
    var target = !string.IsNullOrWhiteSpace(returnUrl) && returnUrl.StartsWith('/') && !returnUrl.StartsWith("//")
        ? returnUrl
        : "/";
    return Results.Redirect(target);
}).RequireAuthorization();

foreach (var oldPath in new[] { "/schedules", "/screen-time", "/alerts", "/family", "/live", "/live-view" })
{
    app.MapGet(oldPath, (HttpContext context) =>
    {
        var isOwner = string.Equals(context.User.FindFirstValue("family_role"), "Owner", StringComparison.OrdinalIgnoreCase);
        var permissions = int.TryParse(context.User.FindFirstValue("permissions"), out var value)
            ? (ParentPermissions)value
            : ParentPermissions.None;
        var target = NavRedirects.Resolve(oldPath, permissions, isOwner) ?? "/";
        return Results.Redirect(NavRedirects.AppendQuery(target, context.Request.QueryString.Value));
    });
}

app.MapRazorPages();
app.MapRazorComponents<App>().AddInteractiveServerRenderMode();
app.MapHub<ParentalHub>("/hubs/device");

app.MapGet("/health", async (ParentalDbContext db, BuildInfo build, CancellationToken ct) =>
{
    try
    {
        await db.Database.ExecuteSqlRawAsync("SELECT 1", ct);
        return Results.Ok(new { status = "ok", database = "ok", utc = DateTime.UtcNow, version = build.DisplayVersion });
    }
    catch (Exception ex)
    {
        return Results.Json(new { status = "degraded", database = "error", utc = DateTime.UtcNow, detail = ex.GetType().Name, version = build.DisplayVersion }, statusCode: 503);
    }
}).AllowAnonymous();

app.MapGet("/version", (BuildInfo build) => Results.Ok(build.ToDto())).AllowAnonymous();

// Web Push (dashboard notifications for alerts and child messages).
app.MapGet("/api/push/key", async (FamilyScope family, OpControl.Parental.Server.Services.Push.PushService push, CancellationToken ct) =>
{
    await family.AccessAsync(ct);
    return Results.Ok(new { publicKey = await push.GetPublicKeyAsync(ct) });
}).RequireAuthorization();

app.MapPost("/api/push/subscribe", async (OpControl.Parental.Server.Services.Push.PushSubscribeRequest request, HttpContext context, IAntiforgery antiforgery, FamilyScope family, OpControl.Parental.Server.Services.Push.PushService push, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    await family.AccessAsync(ct);
    try
    {
        await push.SubscribeAsync(family.FamilyId, family.ParentId, request, ct);
        return Results.Ok(new { ok = true });
    }
    catch (InvalidOperationException ex)
    {
        return Results.BadRequest(new { error = ex.Message });
    }
}).RequireAuthorization();

app.MapPost("/api/push/unsubscribe", async (OpControl.Parental.Server.Services.Push.PushEndpointRequest request, HttpContext context, IAntiforgery antiforgery, FamilyScope family, OpControl.Parental.Server.Services.Push.PushService push, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    await family.AccessAsync(ct);
    await push.UnsubscribeAsync(family.ParentId, request.Endpoint ?? "", ct);
    return Results.Ok(new { ok = true });
}).RequireAuthorization();

app.MapPost("/api/push/test", async (OpControl.Parental.Server.Services.Push.PushEndpointRequest request, HttpContext context, IAntiforgery antiforgery, FamilyScope family, OpControl.Parental.Server.Services.Push.PushService push, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    await family.AccessAsync(ct);
    var (ok, error, renew) = await push.SendTestAsync(family.ParentId, request.Endpoint ?? "", ct);
    return ok ? Results.Ok(new { ok = true }) : Results.BadRequest(new { error, renew });
}).RequireAuthorization();

app.MapPost("/api/enroll", async (EnrollRequest request, EnrollmentService enrollment, CancellationToken ct) =>
{
    try
    {
        var response = await enrollment.RedeemAsync(request, ct);
        return Results.Ok(response);
    }
    catch (EnrollmentException ex)
    {
        return Results.BadRequest(new { error = ex.Message });
    }
}).AllowAnonymous().RequireRateLimiting("enroll");

app.MapPost("/api/device/refresh", async (ClaimsPrincipal user, DeviceAuthService auth, CancellationToken ct) =>
{
    var value = user.FindFirstValue(ParentalClaims.DeviceId);
    if (!Guid.TryParse(value, out var deviceId))
        return Results.Unauthorized();
    var (_, token) = await auth.RefreshAsync(deviceId, ct);
    return Results.Ok(new DeviceRefreshResponse(token, DateTime.UtcNow.AddDays(365)));
}).RequireAuthorization(new AuthorizeAttribute { AuthenticationSchemes = DeviceTokenAuthenticationHandler.SchemeName });

app.MapGet("/api/children/{childId:guid}/state", async (Guid childId, FamilyScope family, LockService locks, CancellationToken ct) =>
{
    await family.RequireAsync(ParentPermissions.ViewReports, ct);
    var state = await locks.GetStateAsync(family.FamilyId, childId, null, ct);
    return Results.Ok(state);
}).RequireAuthorization();

app.MapPost("/api/children/{childId:guid}/lock", async (Guid childId, HttpContext context, IAntiforgery antiforgery, FamilyScope family, LockService locks, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    await family.RequireAsync(ParentPermissions.LockUnlockBonus, ct);
    var state = await locks.ApplyAsync(family.FamilyId, childId, family.ParentId, LockAction.Lock, null, ct);
    return Results.Ok(state);
}).RequireAuthorization();

app.MapPost("/api/children/{childId:guid}/unlock", async (Guid childId, HttpContext context, IAntiforgery antiforgery, FamilyScope family, LockService locks, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    await family.RequireAsync(ParentPermissions.LockUnlockBonus, ct);
    var state = await locks.ApplyAsync(family.FamilyId, childId, family.ParentId, LockAction.Unlock, null, ct);
    return Results.Ok(state);
}).RequireAuthorization();

app.MapPost("/api/children/{childId:guid}/bonus", async (Guid childId, BonusRequest request, HttpContext context, IAntiforgery antiforgery, FamilyScope family, LockService locks, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    await family.RequireAsync(ParentPermissions.LockUnlockBonus, ct);
    var state = await locks.ApplyAsync(family.FamilyId, childId, family.ParentId, LockAction.Bonus, request.Minutes, ct);
    return Results.Ok(state);
}).RequireAuthorization();

app.MapPost("/api/devices/{deviceId:guid}/lock", async (Guid deviceId, DeviceLockRequest request, HttpContext context, IAntiforgery antiforgery, FamilyScope family, LockService locks, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    await family.RequireAsync(ParentPermissions.LockUnlockBonus, ct);
    try
    {
        var state = await locks.LockDeviceAsync(family.FamilyId, deviceId, family.ParentId, request.Minutes, request.UntilUtc, ct);
        return Results.Ok(state);
    }
    catch (InvalidOperationException ex)
    {
        return Results.BadRequest(new { error = ex.Message });
    }
}).RequireAuthorization();

app.MapPost("/api/devices/{deviceId:guid}/unlock", async (Guid deviceId, HttpContext context, IAntiforgery antiforgery, FamilyScope family, LockService locks, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    await family.RequireAsync(ParentPermissions.LockUnlockBonus, ct);
    try
    {
        var state = await locks.UnlockDeviceAsync(family.FamilyId, deviceId, family.ParentId, ct);
        return Results.Ok(state);
    }
    catch (InvalidOperationException ex)
    {
        return Results.BadRequest(new { error = ex.Message });
    }
}).RequireAuthorization();

app.MapPost("/api/children/{childId:guid}/focus", async (Guid childId, FocusRequest request, HttpContext context, IAntiforgery antiforgery, FamilyScope family, LockService locks, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    await family.RequireAsync(ParentPermissions.LockUnlockBonus, ct);
    try
    {
        var count = await locks.StartFocusAsync(family.FamilyId, childId, family.ParentId, request.Minutes, request.UntilUtc, ct);
        return Results.Ok(new { ok = true, devices = count });
    }
    catch (InvalidOperationException ex)
    {
        return Results.BadRequest(new { error = ex.Message });
    }
}).RequireAuthorization();

app.MapPost("/api/children/{childId:guid}/focus/end", async (Guid childId, HttpContext context, IAntiforgery antiforgery, FamilyScope family, LockService locks, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    await family.RequireAsync(ParentPermissions.LockUnlockBonus, ct);
    try
    {
        var count = await locks.EndFocusAsync(family.FamilyId, childId, family.ParentId, ct);
        return Results.Ok(new { ok = true, devices = count });
    }
    catch (InvalidOperationException ex)
    {
        return Results.BadRequest(new { error = ex.Message });
    }
}).RequireAuthorization();

app.MapPost("/api/children/{childId:guid}/pin", async (Guid childId, PinRequest request, HttpContext context, IAntiforgery antiforgery, FamilyScope family, LockService locks, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    await family.RequireAsync(ParentPermissions.ManagePin, ct);
    try
    {
        await locks.SetPinAsync(family.FamilyId, childId, request.Pin, ct);
        return Results.Ok(new { ok = true });
    }
    catch (Exception ex) when (ex is InvalidOperationException or UnauthorizedAccessException)
    {
        return Results.BadRequest(new { error = ex.Message });
    }
}).RequireAuthorization();

app.MapPost("/api/children/{childId:guid}/pin/clear", async (Guid childId, HttpContext context, IAntiforgery antiforgery, FamilyScope family, LockService locks, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    await family.RequireAsync(ParentPermissions.ManagePin, ct);
    await locks.ClearPinAsync(family.FamilyId, childId, ct);
    return Results.Ok(new { ok = true });
}).RequireAuthorization();

app.MapPost("/api/device/override", async (DeviceOverrideRequest request, ClaimsPrincipal user, ParentalDbContext db, LockService locks, CancellationToken ct) =>
{
    var value = user.FindFirstValue(ParentalClaims.DeviceId);
    if (!Guid.TryParse(value, out var deviceId)) return Results.Unauthorized();
    var device = await db.Devices.FirstOrDefaultAsync(d => d.Id == deviceId && !d.IsRevoked, ct);
    if (device is null) return Results.Unauthorized();
    try
    {
        var state = await locks.ApplyDeviceOverrideAsync(device, request, ct);
        return Results.Ok(state);
    }
    catch (InvalidOperationException ex)
    {
        return Results.BadRequest(new { error = ex.Message });
    }
}).RequireAuthorization(new AuthorizeAttribute { AuthenticationSchemes = DeviceTokenAuthenticationHandler.SchemeName });

app.MapGet("/api/website-review/favicon", async (string domain, HttpContext context, FamilyScope family, SiteReviewService review, CancellationToken ct) =>
{
    await family.RequireAsync(ParentPermissions.WebsiteRules, ct);
    var icon = await review.GetFaviconAsync(domain, ct);
    if (icon is null) return Results.NotFound();
    context.Response.Headers.CacheControl = "private, max-age=604800";
    return Results.File(icon.Value.Bytes, icon.Value.ContentType);
}).RequireAuthorization();

app.MapPost("/api/children/{childId:guid}/websites", async (Guid childId, WebsiteRuleRequest request, HttpContext context, IAntiforgery antiforgery, FamilyScope family, RuleService rules, LockService locks, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    await family.RequireAsync(ParentPermissions.WebsiteRules, ct);
    try
    {
        var rule = await rules.UpsertWebsiteRuleAsync(family.FamilyId, childId, family.ParentId, request.Domain, request.Blocked, request.Mode, request.ScheduleId, ct);
        await locks.PublishDeviceStateAsync(family.FamilyId, childId, ct);
        return Results.Ok(new { id = rule.Id });
    }
    catch (InvalidOperationException ex) { return Results.BadRequest(new { error = ex.Message }); }
}).RequireAuthorization();

app.MapPost("/api/children/{childId:guid}/websites/{ruleId:guid}/delete", async (Guid childId, Guid ruleId, HttpContext context, IAntiforgery antiforgery, FamilyScope family, RuleService rules, LockService locks, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    await family.RequireAsync(ParentPermissions.WebsiteRules, ct);
    await rules.RemoveWebsiteRuleAsync(family.FamilyId, childId, family.ParentId, ruleId, ct);
    await locks.PublishDeviceStateAsync(family.FamilyId, childId, ct);
    return Results.Ok(new { ok = true });
}).RequireAuthorization();

app.MapPost("/api/children/{childId:guid}/apps", async (Guid childId, AppRuleRequest request, HttpContext context, IAntiforgery antiforgery, FamilyScope family, RuleService rules, LockService locks, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    await family.RequireAsync(ParentPermissions.AppRules, ct);
    try
    {
        var rule = await rules.UpsertAppRuleAsync(family.FamilyId, childId, family.ParentId, request.Identity, request.DisplayName, request.Publisher, request.Blocked, request.Mode, request.ScheduleId, ct);
        await locks.PublishDeviceStateAsync(family.FamilyId, childId, ct);
        return Results.Ok(new { id = rule.Id });
    }
    catch (InvalidOperationException ex) { return Results.BadRequest(new { error = ex.Message }); }
}).RequireAuthorization();

app.MapPost("/api/children/{childId:guid}/apps/{ruleId:guid}/delete", async (Guid childId, Guid ruleId, HttpContext context, IAntiforgery antiforgery, FamilyScope family, RuleService rules, LockService locks, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    await family.RequireAsync(ParentPermissions.AppRules, ct);
    await rules.RemoveAppRuleAsync(family.FamilyId, childId, family.ParentId, ruleId, ct);
    await locks.PublishDeviceStateAsync(family.FamilyId, childId, ct);
    return Results.Ok(new { ok = true });
}).RequireAuthorization();

app.MapPost("/api/children/{childId:guid}/item-bonus", async (Guid childId, ItemBonusRequest request, HttpContext context, IAntiforgery antiforgery, FamilyScope family, RuleService rules, LockService locks, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    var access = await family.AccessAsync(ct);
    access.Require(request.RuleType == "site" ? ParentPermissions.WebsiteRules : ParentPermissions.AppRules);
    try
    {
        await rules.AddItemBonusAsync(family.FamilyId, childId, family.ParentId, request.RuleType, request.Identity, request.Minutes, request.AppliedUtc, ct);
        await locks.PublishDeviceStateAsync(family.FamilyId, childId, ct);
        return Results.Ok(new { ok = true });
    }
    catch (InvalidOperationException ex) { return Results.BadRequest(new { error = ex.Message }); }
}).RequireAuthorization();

app.MapPost("/api/children/{childId:guid}/screen-time-limit", async (Guid childId, ScreenTimeLimitRequest request, HttpContext context, IAntiforgery antiforgery, FamilyScope family, UsageService usage, LockService locks, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    await family.RequireAsync(ParentPermissions.SchedulesLimits, ct);
    try
    {
        await usage.SetLimitAsync(family.FamilyId, childId, family.ParentId, request.Enabled, request.SpokenWarnings,
            request.Monday, request.Tuesday, request.Wednesday, request.Thursday, request.Friday, request.Saturday, request.Sunday, ct);
        await locks.PublishDeviceStateAsync(family.FamilyId, childId, ct);
        return Results.Ok(new { ok = true });
    }
    catch (InvalidOperationException ex) { return Results.BadRequest(new { error = ex.Message }); }
}).RequireAuthorization();

app.MapGet("/api/devices/{deviceId:guid}/tv/config", async (Guid deviceId, FamilyScope family, ParentalDbContext db, TvConfigService configs, CancellationToken ct) =>
{
    await family.RequireAsync(ParentPermissions.ManageDevices, ct);
    var device = await db.Devices.AsNoTracking().FirstOrDefaultAsync(d => d.Id == deviceId && d.FamilyId == family.FamilyId && !d.IsRevoked, ct);
    if (device is null) return Results.NotFound();
    var env = await configs.GetAsync(family.FamilyId, deviceId, ct);
    return env is null ? Results.NoContent() : Results.Ok(env);
}).RequireAuthorization();

app.MapPut("/api/devices/{deviceId:guid}/tv/config", async (Guid deviceId, TvConfigSaveRequest request, HttpContext context, IAntiforgery antiforgery, FamilyScope family, ParentalDbContext db, TvConfigService configs, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    await family.RequireAsync(ParentPermissions.ManageDevices, ct);
    var access = await family.AccessAsync(ct);
    var device = await db.Devices.AsNoTracking().FirstOrDefaultAsync(d => d.Id == deviceId && d.FamilyId == family.FamilyId && !d.IsRevoked, ct);
    if (device is null) return Results.NotFound();
    try
    {
        var env = await configs.SaveAsync(family.FamilyId, deviceId, request.BaseRevision, request.ConfigJson, family.ParentId, access.DisplayName, ct);
        return Results.Ok(env);
    }
    catch (TvConfigException ex) when (ex.Conflict)
    {
        return Results.Json(new { error = ex.Message, current = ex.Current }, statusCode: StatusCodes.Status409Conflict);
    }
    catch (TvConfigException ex) { return Results.BadRequest(new { error = ex.Message }); }
}).RequireAuthorization();

app.MapGet("/api/devices/{deviceId:guid}/tv/apps", async (Guid deviceId, FamilyScope family, ParentalDbContext db, TvAppsService apps, CancellationToken ct) =>
{
    await family.RequireAsync(ParentPermissions.ManageDevices, ct);
    var device = await db.Devices.AsNoTracking().FirstOrDefaultAsync(d => d.Id == deviceId && d.FamilyId == family.FamilyId && !d.IsRevoked, ct);
    if (device is null) return Results.NotFound();
    var rows = await apps.GetAsync(family.FamilyId, deviceId, ct);
    return Results.Ok(rows.Select(a => new { packageName = a.PackageName, label = a.Label, version = a.Version, hasBanner = a.BannerWebp is not null }));
}).RequireAuthorization();

app.MapGet("/api/devices/{deviceId:guid}/tv/apps/{package}/banner", async (Guid deviceId, string package, FamilyScope family, ParentalDbContext db, TvAppsService apps, CancellationToken ct) =>
{
    await family.RequireAsync(ParentPermissions.ManageDevices, ct);
    var device = await db.Devices.AsNoTracking().FirstOrDefaultAsync(d => d.Id == deviceId && d.FamilyId == family.FamilyId && !d.IsRevoked, ct);
    if (device is null) return Results.NotFound();
    var bytes = await apps.GetBannerAsync(family.FamilyId, deviceId, package, ct);
    return bytes is null ? Results.NotFound() : Results.File(bytes, "image/webp");
}).RequireAuthorization();

app.MapPost("/api/devices/{deviceId:guid}/tv/pictures", async (Guid deviceId, string? kind, HttpContext context, IAntiforgery antiforgery, FamilyScope family, ParentalDbContext db, TvPictureService pictures, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    await family.RequireAsync(ParentPermissions.ManageDevices, ct);
    var device = await db.Devices.AsNoTracking().FirstOrDefaultAsync(d => d.Id == deviceId && d.FamilyId == family.FamilyId && !d.IsRevoked, ct);
    if (device is null) return Results.NotFound();
    try
    {
        var row = await pictures.UploadAsync(device, context.Request.Body, kind ?? "app", family.ParentId, ct);
        return Results.Ok(new TvPictureUploadedDto(row.Hash, row.Width, row.Height, row.Bytes));
    }
    catch (TvPictureException ex) { return Results.BadRequest(new { error = ex.Message }); }
}).RequireAuthorization();

app.MapGet("/api/devices/{deviceId:guid}/tv/pictures/{hash}", async (Guid deviceId, string hash, FamilyScope family, ParentalDbContext db, TvPictureService pictures, CancellationToken ct) =>
{
    await family.RequireAsync(ParentPermissions.ManageDevices, ct);
    var device = await db.Devices.AsNoTracking().FirstOrDefaultAsync(d => d.Id == deviceId && d.FamilyId == family.FamilyId && !d.IsRevoked, ct);
    if (device is null) return Results.NotFound();
    var bytes = await pictures.ReadForParentAsync(family.FamilyId, deviceId, hash, ct);
    return bytes is null ? Results.NotFound() : Results.File(bytes, "image/webp");
}).RequireAuthorization();

app.MapGet("/api/device/tv/config", async (ClaimsPrincipal user, ParentalDbContext db, TvConfigService configs, CancellationToken ct) =>
{
    var device = await DeviceFromClaimsAsync(user, db, ct);
    if (device is null) return Results.Unauthorized();
    var env = await configs.GetForDeviceAsync(device, ct);
    return env is null ? Results.NoContent() : Results.Ok(env);
}).RequireAuthorization(new AuthorizeAttribute { AuthenticationSchemes = DeviceTokenAuthenticationHandler.SchemeName });

app.MapPost("/api/device/tv/config", async (TvConfigSaveRequest request, ClaimsPrincipal user, ParentalDbContext db, TvConfigService configs, CancellationToken ct) =>
{
    var device = await DeviceFromClaimsAsync(user, db, ct);
    if (device is null) return Results.Unauthorized();
    try
    {
        var env = await configs.SaveAsync(device.FamilyId, device.Id, request.BaseRevision, request.ConfigJson, null, device.Name, ct);
        return Results.Ok(env);
    }
    catch (TvConfigException ex) when (ex.Conflict)
    {
        return Results.Json(new { error = ex.Message, current = ex.Current }, statusCode: StatusCodes.Status409Conflict);
    }
    catch (TvConfigException ex) { return Results.BadRequest(new { error = ex.Message }); }
}).RequireAuthorization(new AuthorizeAttribute { AuthenticationSchemes = DeviceTokenAuthenticationHandler.SchemeName });

app.MapPost("/api/device/tv/apps", async (TvAppsReportRequest request, ClaimsPrincipal user, ParentalDbContext db, TvAppsService apps, CancellationToken ct) =>
{
    var device = await DeviceFromClaimsAsync(user, db, ct);
    if (device is null) return Results.Unauthorized();
    try
    {
        await apps.SyncAsync(device, request, ct);
        return Results.Ok(new { ok = true });
    }
    catch (InvalidOperationException ex) { return Results.BadRequest(new { error = ex.Message }); }
}).RequireAuthorization(new AuthorizeAttribute { AuthenticationSchemes = DeviceTokenAuthenticationHandler.SchemeName });

app.MapGet("/api/device/tv/pictures/{hash}", async (string hash, HttpContext context, ClaimsPrincipal user, ParentalDbContext db, TvPictureService pictures, CancellationToken ct) =>
{
    var device = await DeviceFromClaimsAsync(user, db, ct);
    if (device is null) return Results.Unauthorized();
    var bytes = await pictures.ReadForDeviceAsync(device, hash, ct);
    if (bytes is null) return Results.NotFound();
    context.Response.Headers.CacheControl = "private, max-age=86400";
    return Results.File(bytes, "image/webp");
}).RequireAuthorization(new AuthorizeAttribute { AuthenticationSchemes = DeviceTokenAuthenticationHandler.SchemeName });

app.MapPost("/api/devices/{deviceId:guid}/daily-limit", async (Guid deviceId, DeviceDailyLimitRequest request, HttpContext context, IAntiforgery antiforgery, FamilyScope family, UsageService usage, LockService locks, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    await family.RequireAsync(ParentPermissions.SchedulesLimits, ct);
    try
    {
        var device = await usage.EnsureDeviceInFamilyAsync(family.FamilyId, deviceId, ct);
        await usage.SetDeviceLimitAsync(family.FamilyId, deviceId, family.ParentId, request.UsesOwnDailyLimit, request.Enabled,
            request.Monday, request.Tuesday, request.Wednesday, request.Thursday, request.Friday, request.Saturday, request.Sunday, ct);
        await locks.PublishDeviceStateAsync(family.FamilyId, device.ChildId, ct);
        return Results.Ok(new { ok = true });
    }
    catch (InvalidOperationException ex) { return Results.BadRequest(new { error = ex.Message }); }
}).RequireAuthorization();

app.MapPost("/api/children/{childId:guid}/app-limit", async (Guid childId, AppLimitRequest request, HttpContext context, IAntiforgery antiforgery, FamilyScope family, RuleService rules, LockService locks, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    await family.RequireAsync(ParentPermissions.SchedulesLimits, ct);
    try
    {
        await rules.SetAppLimitAsync(family.FamilyId, childId, family.ParentId, request.Identity, request.DisplayName, request.Publisher, request.Minutes, request.AlwaysAllowed, ct);
        await locks.PublishDeviceStateAsync(family.FamilyId, childId, ct);
        return Results.Ok(new { ok = true });
    }
    catch (InvalidOperationException ex) { return Results.BadRequest(new { error = ex.Message }); }
}).RequireAuthorization();

app.MapPost("/api/children/{childId:guid}/alerts/{alertId:guid}/read", async (Guid childId, Guid alertId, HttpContext context, IAntiforgery antiforgery, FamilyScope family, AlertService alerts, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    await family.RequireAsync(ParentPermissions.ViewReports, ct);
    await alerts.MarkReadAsync(family.FamilyId, childId, alertId, ct);
    return Results.Ok(new { ok = true });
}).RequireAuthorization();

app.MapPost("/api/children/{childId:guid}/alerts/read-all", async (Guid childId, HttpContext context, IAntiforgery antiforgery, FamilyScope family, AlertService alerts, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    await family.RequireAsync(ParentPermissions.ViewReports, ct);
    await alerts.MarkAllReadAsync(family.FamilyId, childId, ct);
    return Results.Ok(new { ok = true });
}).RequireAuthorization();

app.MapPost("/api/children/{childId:guid}/categories/{key}", async (Guid childId, string key, CategoryToggleRequest request, HttpContext context, IAntiforgery antiforgery, FamilyScope family, RuleService rules, LockService locks, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    await family.RequireAsync(ParentPermissions.WebsiteRules, ct);
    try
    {
        await rules.ToggleCategoryAsync(family.FamilyId, childId, family.ParentId, key, request.Enabled, ct);
        await locks.PublishDeviceStateAsync(family.FamilyId, childId, ct);
        return Results.Ok(new { ok = true });
    }
    catch (InvalidOperationException ex) { return Results.BadRequest(new { error = ex.Message }); }
}).RequireAuthorization();

app.MapPost("/api/device/visits", async (VisitBatchRequest request, ClaimsPrincipal user, ParentalDbContext db, RuleService rules, CancellationToken ct) =>
{
    var device = await DeviceFromClaimsAsync(user, db, ct);
    if (device is null) return Results.Unauthorized();
    await rules.SyncVisitsAsync(device, request, ct);
    return Results.Ok(new { ok = true });
}).RequireAuthorization(new AuthorizeAttribute { AuthenticationSchemes = DeviceTokenAuthenticationHandler.SchemeName });

app.MapPost("/api/device/apps/inventory", async (AppInventoryRequest request, ClaimsPrincipal user, ParentalDbContext db, RuleService rules, CancellationToken ct) =>
{
    var device = await DeviceFromClaimsAsync(user, db, ct);
    if (device is null) return Results.Unauthorized();
    await rules.SyncAppInventoryAsync(device, request, ct);
    return Results.Ok(new { ok = true });
}).RequireAuthorization(new AuthorizeAttribute { AuthenticationSchemes = DeviceTokenAuthenticationHandler.SchemeName });

app.MapPost("/api/device/block-events", async (BlockEventRequest request, ClaimsPrincipal user, ParentalDbContext db, RuleService rules, CancellationToken ct) =>
{
    var device = await DeviceFromClaimsAsync(user, db, ct);
    if (device is null) return Results.Unauthorized();
    await rules.SyncBlockEventsAsync(device, request, ct);
    return Results.Ok(new { ok = true });
}).RequireAuthorization(new AuthorizeAttribute { AuthenticationSchemes = DeviceTokenAuthenticationHandler.SchemeName });

app.MapPost("/api/device/usage", async (UsageBatchRequest request, ClaimsPrincipal user, ParentalDbContext db, UsageService usage, CancellationToken ct) =>
{
    var device = await DeviceFromClaimsAsync(user, db, ct);
    if (device is null) return Results.Unauthorized();
    await usage.SyncUsageAsync(device, request, ct);
    return Results.Ok(new { ok = true });
}).RequireAuthorization(new AuthorizeAttribute { AuthenticationSchemes = DeviceTokenAuthenticationHandler.SchemeName });

app.MapPost("/api/device/tamper", async (TamperEventRequest request, ClaimsPrincipal user, ParentalDbContext db, RuleService rules, CancellationToken ct) =>
{
    var device = await DeviceFromClaimsAsync(user, db, ct);
    if (device is null) return Results.Unauthorized();
    await rules.SyncTamperEventsAsync(device, request, ct);
    return Results.Ok(new { ok = true });
}).RequireAuthorization(new AuthorizeAttribute { AuthenticationSchemes = DeviceTokenAuthenticationHandler.SchemeName });

app.MapPost("/api/device/location/points", async (LocationBatchRequest request, HttpContext context, ClaimsPrincipal user, ParentalDbContext db, LocationService location, LocationRateLimiter limiter, CancellationToken ct) =>
{
    var device = await DeviceFromClaimsAsync(user, db, ct);
    if (device is null) return Results.Unauthorized();
    if (context.Request.ContentLength is { } length && length > 256 * 1024)
        return Results.StatusCode(StatusCodes.Status413PayloadTooLarge);
    if (!limiter.TryAcquire(device.Id, DateTime.UtcNow))
        return Results.Json(new { error = AppText.Get("Error.LocationRateLimit") }, statusCode: StatusCodes.Status429TooManyRequests);
    try
    {
        var result = await location.ProcessBatchAsync(device, request, ct);
        return Results.Ok(new { ok = true, accepted = result.Accepted, duplicates = result.Duplicates });
    }
    catch (LocationValidationException ex)
    {
        return Results.BadRequest(new { error = ex.Message });
    }
}).RequireAuthorization(new AuthorizeAttribute { AuthenticationSchemes = DeviceTokenAuthenticationHandler.SchemeName });

app.MapPost("/api/device/location/status", async (LocationStatusRequest request, ClaimsPrincipal user, ParentalDbContext db, LocationService location, CancellationToken ct) =>
{
    var device = await DeviceFromClaimsAsync(user, db, ct);
    if (device is null) return Results.Unauthorized();
    try
    {
        await location.ProcessStatusAsync(device, request, ct);
        return Results.Ok(new { ok = true });
    }
    catch (LocationValidationException ex)
    {
        return Results.BadRequest(new { error = ex.Message });
    }
}).RequireAuthorization(new AuthorizeAttribute { AuthenticationSchemes = DeviceTokenAuthenticationHandler.SchemeName });

app.MapGet("/api/device/categories/{key}", async (string key, int? since, ClaimsPrincipal user, ParentalDbContext db, RuleService rules, CancellationToken ct) =>
{
    var device = await DeviceFromClaimsAsync(user, db, ct);
    if (device is null) return Results.Unauthorized();
    try
    {
        var delta = await rules.GetCategoryDeltaAsync(key, since ?? 0, device.FamilyId, device.ChildId, ct);
        return Results.Ok(delta);
    }
    catch (InvalidOperationException ex)
    {
        return Results.NotFound(new { error = ex.Message });
    }
}).RequireAuthorization(new AuthorizeAttribute { AuthenticationSchemes = DeviceTokenAuthenticationHandler.SchemeName });

app.MapGet("/api/device/categories/{key}/snapshot", async (string key, int? since, HttpContext context, ClaimsPrincipal user, ParentalDbContext db, RuleService rules, CancellationToken ct) =>
{
    var device = await DeviceFromClaimsAsync(user, db, ct);
    if (device is null) return Results.Unauthorized();
    try
    {
        var snapshot = await rules.GetCategorySnapshotAsync(key, since ?? 0, device.FamilyId, device.ChildId, ct);
        if (!snapshot.Enabled || snapshot.Content is null || snapshot.Content.Length == 0)
            return Results.NoContent();
        context.Response.Headers["X-Category-Version"] = snapshot.Version.ToString(System.Globalization.CultureInfo.InvariantCulture);
        context.Response.Headers["X-Category-Count"] = snapshot.DomainCount.ToString(System.Globalization.CultureInfo.InvariantCulture);
        context.Response.Headers.CacheControl = "no-store";
        return Results.Bytes(snapshot.Content, "application/gzip");
    }
    catch (InvalidOperationException ex)
    {
        return Results.NotFound(new { error = ex.Message });
    }
}).RequireAuthorization(new AuthorizeAttribute { AuthenticationSchemes = DeviceTokenAuthenticationHandler.SchemeName });

app.MapPost("/api/enrollment-codes", async (EnrollmentCodeRequest request, HttpContext context, IAntiforgery antiforgery, FamilyScope family, EnrollmentService enrollment, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    await family.RequireAsync(ParentPermissions.ManageDevices, ct);
    try
    {
        var (code, expires) = await enrollment.CreateCodeAsync(family.FamilyId, request.ChildId, family.ParentId, ct);
        return Results.Ok(new { code, expiresUtc = expires });
    }
    catch (EnrollmentException ex)
    {
        return Results.BadRequest(new { error = ex.Message });
    }
}).RequireAuthorization();

app.MapGet("/i/{token}/status", async (string token, InstallService installs, CancellationToken ct) =>
{
    var status = await installs.StatusAsync(token, ct);
    return Results.Ok(new { status = status.Status, childName = status.ChildName, deviceName = status.DeviceName, expiresUtc = status.ExpiresUtc, error = status.Error });
}).AllowAnonymous();

app.MapGet("/i/{token}/download", async (string token, InstallService installs, ReleaseCatalog releases, CancellationToken ct) =>
{
    var status = await installs.StatusAsync(token, ct);
    if (status.Status != "pending") return Results.NotFound(new { error = status.Error ?? AppText.Get("Error.InstallLinkUsed") });
    var link = await installs.FindAsync(token, ct);
    if (link is null) return Results.NotFound();
    if (link.Platform == DevicePlatform.Android)
    {
        var apk = releases.CurrentApk();
        if (apk is null || !File.Exists(apk.Value.Path))
            return Results.NotFound(new { error = AppText.Get("Error.InstallerNotPublished") });
        return Results.File(apk.Value.Path, "application/vnd.android.package-archive", $"OpControlParental-{apk.Value.Version}.apk", enableRangeProcessing: true);
    }
    var release = releases.CurrentSetup();
    if (release?.SetupPath is null || !File.Exists(release.SetupPath))
        return Results.NotFound(new { error = AppText.Get("Error.InstallerNotPublished") });
    var code = installs.UnprotectCode(link);
    var fileName = string.IsNullOrWhiteSpace(code) ? $"OpControlParental-Setup-{release.Version}.exe" : $"OpControlParental-{code}.exe";
    return Results.File(release.SetupPath, "application/vnd.microsoft.portable-executable", fileName, enableRangeProcessing: true);
}).AllowAnonymous();

app.MapGet("/i/{token}/qr.png", (string token, InstallService installs) =>
{
    var url = $"{installs.BaseUrl}/i/{token}";
    using var generator = new QRCoder.QRCodeGenerator();
    using var data = generator.CreateQrCode(url, QRCoder.QRCodeGenerator.ECCLevel.Q);
    var png = new QRCoder.PngByteQRCode(data).GetGraphic(8);
    return Results.File(png, "image/png");
}).AllowAnonymous();

app.MapGet("/downloads/setup", (ReleaseCatalog releases) =>
{
    var release = releases.CurrentSetup();
    if (release?.SetupPath is null || !File.Exists(release.SetupPath)) return Results.NotFound(new { error = AppText.Get("Error.NoInstaller") });
    return Results.File(release.SetupPath, "application/vnd.microsoft.portable-executable", $"OpControlParental-Setup-{release.Version}.exe", enableRangeProcessing: true);
}).RequireAuthorization();

app.MapGet("/downloads/msi", (ReleaseCatalog releases) =>
{
    var release = releases.Current();
    if (release?.MsiPath is null || !File.Exists(release.MsiPath)) return Results.NotFound(new { error = AppText.Get("Error.NoMsi") });
    return Results.File(release.MsiPath, "application/octet-stream", $"OpControlParental-{release.Version}.msi", enableRangeProcessing: true);
}).RequireAuthorization();

app.MapGet("/downloads/apk", (ReleaseCatalog releases) =>
{
    var apk = releases.CurrentApkInfo();
    if (apk is null || !File.Exists(apk.Path)) return Results.NotFound(new { error = AppText.Get("Install.NoAndroidApp") });
    return Results.File(apk.Path, "application/vnd.android.package-archive", $"OpControlParental-{apk.Version}.apk", enableRangeProcessing: true);
}).RequireAuthorization();

app.MapGet("/api/releases", (ReleaseCatalog releases) =>
{
    var current = releases.CurrentInfo();
    var apk = releases.CurrentApkInfo();
    return Results.Ok(new
    {
        current,
        apk = apk is null ? null : new
        {
            version = apk.Version,
            sha256 = apk.Sha256,
            sizeBytes = apk.SizeBytes,
            publishedUtc = apk.PublishedUtc,
            downloadPath = "/downloads/apk",
            signedBy = AndroidRelease.Publisher,
            certificateSha256 = AndroidRelease.CertificateSha256
        },
        all = releases.All().Select(r => r.ToDto(null))
    });
}).RequireAuthorization();

app.MapPost("/api/install-links", async (InstallLinkCreateRequest request, HttpContext context, IAntiforgery antiforgery, FamilyScope family, InstallService installs, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    await family.RequireAsync(ParentPermissions.ManageDevices, ct);
    try
    {
        var created = await installs.CreateAsync(family.FamilyId, request.ChildId, family.ParentId, request.Platform, ct);
        return Results.Ok(created);
    }
    catch (EnrollmentException ex) { return Results.BadRequest(new { error = ex.Message }); }
}).RequireAuthorization();

app.MapGet("/api/install-links", async (FamilyScope family, InstallService installs, CancellationToken ct) =>
    Results.Ok(await installs.ListAsync(family.FamilyId, ct))).RequireAuthorization();

app.MapPost("/api/install-links/{linkId:guid}/revoke", async (Guid linkId, HttpContext context, IAntiforgery antiforgery, FamilyScope family, InstallService installs, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    await family.RequireAsync(ParentPermissions.ManageDevices, ct);
    var ok = await installs.RevokeAsync(family.FamilyId, linkId, ct);
    return ok ? Results.Ok(new { ok = true }) : Results.NotFound();
}).RequireAuthorization();

app.MapPost("/api/devices/{deviceId:guid}/update", async (Guid deviceId, HttpContext context, IAntiforgery antiforgery, FamilyScope family, UpdateService updates, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    await family.RequireAsync(ParentPermissions.ManageDevices, ct);
    try
    {
        var update = await updates.RequestAsync(family.FamilyId, deviceId, family.ParentId, ct);
        return Results.Ok(new { ok = true, id = update.Id, toVersion = update.ToVersion });
    }
    catch (InvalidOperationException ex) { return Results.BadRequest(new { error = ex.Message }); }
}).RequireAuthorization();

app.MapGet("/api/device/update", async (ClaimsPrincipal user, ParentalDbContext db, UpdateService updates, CancellationToken ct) =>
{
    var device = await DeviceFromClaimsAsync(user, db, ct);
    if (device is null) return Results.Unauthorized();
    var info = updates.BuildInfo(device);
    return Results.Ok(info);
}).RequireAuthorization(new AuthorizeAttribute { AuthenticationSchemes = DeviceTokenAuthenticationHandler.SchemeName });

app.MapGet("/api/device/update/download", async (string version, ClaimsPrincipal user, ParentalDbContext db, ReleaseCatalog releases, CancellationToken ct) =>
{
    var device = await DeviceFromClaimsAsync(user, db, ct);
    if (device is null) return Results.Unauthorized();
    if (device.Platform == DevicePlatform.Android)
    {
        var apk = releases.CurrentApkInfo();
        if (apk is null || !File.Exists(apk.Path) || !string.Equals(apk.Version, version, StringComparison.OrdinalIgnoreCase))
            return Results.NotFound();
        return Results.File(apk.Path, "application/vnd.android.package-archive", $"OpControlParental-{apk.Version}.apk", enableRangeProcessing: true);
    }
    var release = releases.Get(version);
    if (release?.MsiPath is null || !File.Exists(release.MsiPath)) return Results.NotFound();
    return Results.File(release.MsiPath, "application/octet-stream", $"OpControlParental-{release.Version}.msi", enableRangeProcessing: true);
}).RequireAuthorization(new AuthorizeAttribute { AuthenticationSchemes = DeviceTokenAuthenticationHandler.SchemeName });

app.MapPost("/api/device/update/health", async (DeviceUpdateHealthRequest request, ClaimsPrincipal user, ParentalDbContext db, UpdateService updates, CancellationToken ct) =>
{
    var device = await DeviceFromClaimsAsync(user, db, ct);
    if (device is null) return Results.Unauthorized();
    var result = await updates.RecordHealthAsync(device, request, ct);
    return Results.Ok(new { ok = true, id = result.Id });
}).RequireAuthorization(new AuthorizeAttribute { AuthenticationSchemes = DeviceTokenAuthenticationHandler.SchemeName });

app.MapPost("/api/device/unaccounted", async (UnaccountedBatchRequest request, ClaimsPrincipal user, ParentalDbContext db, UsageService usage, CancellationToken ct) =>
{
    var device = await DeviceFromClaimsAsync(user, db, ct);
    if (device is null) return Results.Unauthorized();
    await usage.SyncUnaccountedAsync(device, request, ct);
    return Results.Ok(new { ok = true });
}).RequireAuthorization(new AuthorizeAttribute { AuthenticationSchemes = DeviceTokenAuthenticationHandler.SchemeName });

app.MapPost("/api/device/uninstall", async (UninstallReportRequest request, ClaimsPrincipal user, ParentalDbContext db, AlertService alerts, CancellationToken ct) =>
{
    var device = await DeviceFromClaimsAsync(user, db, ct);
    if (device is null) return Results.Unauthorized();
    db.ClientTamperEvents.Add(new ClientTamperEvent
    {
        FamilyId = device.FamilyId,
        ChildId = device.ChildId,
        DeviceId = device.Id,
        Kind = "uninstall-attempted",
        Detail = request.Detail is { Length: > 500 } ? request.Detail[..500] : request.Detail,
        OccurredUtc = DateTime.UtcNow
    });
    await db.SaveChangesAsync(ct);
    await alerts.AddAsync(device.FamilyId, device.ChildId, device.Id, "tampering",
        string.IsNullOrWhiteSpace(request.Detail)
            ? new AlertContent("Alert.Uninstall.Title", "Alert.Uninstall.Detail", device.Name)
            : new AlertContent("Alert.Uninstall.Title", "Alert.Uninstall.DetailMore", device.Name, request.Detail!),
        TimeSpan.FromMinutes(5), ct);
    return Results.Ok(new { ok = true });
}).RequireAuthorization(new AuthorizeAttribute { AuthenticationSchemes = DeviceTokenAuthenticationHandler.SchemeName });


app.MapGet("/api/children/{childId:guid}/messages", async (Guid childId, FamilyScope family, MessageService messages, CancellationToken ct) =>
{
    await family.RequireAsync(ParentPermissions.Messaging, ct);
    return Results.Ok(await messages.GetThreadAsync(family.FamilyId, childId, 300, ct));
}).RequireAuthorization();

app.MapPost("/api/children/{childId:guid}/messages", async (Guid childId, ParentMessageRequest request, HttpContext context, IAntiforgery antiforgery, FamilyScope family, MessageService messages, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    await family.RequireAsync(ParentPermissions.Messaging, ct);
    try
    {
        var created = await messages.SendFromParentAsync(family.FamilyId, family.ParentId, childId, request, ct);
        return Results.Ok(created);
    }
    catch (InvalidOperationException ex) { return Results.BadRequest(new { error = ex.Message }); }
}).RequireAuthorization();

app.MapPost("/api/children/{childId:guid}/messages/read", async (Guid childId, HttpContext context, IAntiforgery antiforgery, FamilyScope family, MessageService messages, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    await family.RequireAsync(ParentPermissions.Messaging, ct);
    await messages.MarkParentReadAsync(family.FamilyId, childId, family.ParentId, ct);
    return Results.Ok(new { ok = true });
}).RequireAuthorization();

app.MapPost("/api/children/{childId:guid}/messages/clear", async (Guid childId, HttpContext context, IAntiforgery antiforgery, FamilyScope family, MessageService messages, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    await family.RequireAsync(ParentPermissions.Messaging, ct);
    await messages.ClearThreadAsync(family.FamilyId, childId, ct);
    return Results.Ok(new { ok = true });
}).RequireAuthorization();

app.MapPost("/api/messages/{messageId:guid}/delete", async (Guid messageId, HttpContext context, IAntiforgery antiforgery, FamilyScope family, MessageService messages, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    await family.RequireAsync(ParentPermissions.Messaging, ct);
    await messages.DeleteAsync(family.FamilyId, messageId, ct);
    return Results.Ok(new { ok = true });
}).RequireAuthorization();

app.MapGet("/api/messages/unread", async (FamilyScope family, MessageService messages, CancellationToken ct) =>
{
    await family.RequireAsync(ParentPermissions.Messaging, ct);
    return Results.Ok(new { count = await messages.UnreadCountAsync(family.FamilyId, ct) });
}).RequireAuthorization();

// The live connection's state for a device whose connection is down, written the way that connection writes it.
var deviceStateJson = new JsonSerializerOptions(JsonSerializerDefaults.Web);
app.MapGet("/api/device/state", async (ClaimsPrincipal user, ParentalDbContext db, LockService locks, CancellationToken ct) =>
{
    var device = await DeviceFromClaimsAsync(user, db, ct);
    if (device is null) return Results.Unauthorized();
    return Results.Json(await locks.GetDeviceStateForDeviceAsync(device, ct), deviceStateJson);
}).RequireAuthorization(new AuthorizeAttribute { AuthenticationSchemes = DeviceTokenAuthenticationHandler.SchemeName });

app.MapGet("/api/device/child-summary", async (ClaimsPrincipal user, ParentalDbContext db, ChildSummaryService summaries, CancellationToken ct) =>
{
    var device = await DeviceFromClaimsAsync(user, db, ct);
    if (device is null) return Results.Unauthorized();
    return Results.Ok(await summaries.BuildAsync(device, ct));
}).RequireAuthorization(new AuthorizeAttribute { AuthenticationSchemes = DeviceTokenAuthenticationHandler.SchemeName });

app.MapGet("/api/device/messages", async (ClaimsPrincipal user, ParentalDbContext db, MessageService messages, CancellationToken ct) =>
{
    var device = await DeviceFromClaimsAsync(user, db, ct);
    if (device is null) return Results.Unauthorized();
    return Results.Ok(await messages.GetThreadForDeviceAsync(device, 300, ct));
}).RequireAuthorization(new AuthorizeAttribute { AuthenticationSchemes = DeviceTokenAuthenticationHandler.SchemeName });

app.MapGet("/api/device/messages/pending", async (ClaimsPrincipal user, ParentalDbContext db, MessageService messages, CancellationToken ct) =>
{
    var device = await DeviceFromClaimsAsync(user, db, ct);
    if (device is null) return Results.Unauthorized();
    return Results.Ok(await messages.GetPendingForDeviceAsync(device, 100, ct));
}).RequireAuthorization(new AuthorizeAttribute { AuthenticationSchemes = DeviceTokenAuthenticationHandler.SchemeName });

app.MapPost("/api/device/messages", async (DeviceMessageRequest request, ClaimsPrincipal user, ParentalDbContext db, MessageService messages, CancellationToken ct) =>
{
    var device = await DeviceFromClaimsAsync(user, db, ct);
    if (device is null) return Results.Unauthorized();
    try
    {
        var created = await messages.SendFromChildAsync(device, request, ct);
        return Results.Ok(created);
    }
    catch (MessageRateLimitException ex)
    {
        return Results.Json(new { error = ex.Message, retryAfterSeconds = ex.RetryAfterSeconds }, statusCode: StatusCodes.Status429TooManyRequests);
    }
}).RequireAuthorization(new AuthorizeAttribute { AuthenticationSchemes = DeviceTokenAuthenticationHandler.SchemeName }).RequireRateLimiting("messages");

app.MapPost("/api/device/messages/{messageId:guid}/delivered", async (Guid messageId, ClaimsPrincipal user, ParentalDbContext db, MessageService messages, CancellationToken ct) =>
{
    var device = await DeviceFromClaimsAsync(user, db, ct);
    if (device is null) return Results.Unauthorized();
    return Results.Ok(await messages.MarkDeliveredAsync(device, messageId, ct));
}).RequireAuthorization(new AuthorizeAttribute { AuthenticationSchemes = DeviceTokenAuthenticationHandler.SchemeName });

app.MapPost("/api/device/messages/{messageId:guid}/seen", async (Guid messageId, ClaimsPrincipal user, ParentalDbContext db, MessageService messages, CancellationToken ct) =>
{
    var device = await DeviceFromClaimsAsync(user, db, ct);
    if (device is null) return Results.Unauthorized();
    return Results.Ok(await messages.MarkSeenAsync(device, messageId, ct));
}).RequireAuthorization(new AuthorizeAttribute { AuthenticationSchemes = DeviceTokenAuthenticationHandler.SchemeName });

app.MapPost("/api/device/messages/{messageId:guid}/ack", async (Guid messageId, ClaimsPrincipal user, ParentalDbContext db, MessageService messages, CancellationToken ct) =>
{
    var device = await DeviceFromClaimsAsync(user, db, ct);
    if (device is null) return Results.Unauthorized();
    return Results.Ok(await messages.MarkAcknowledgedAsync(device, messageId, ct));
}).RequireAuthorization(new AuthorizeAttribute { AuthenticationSchemes = DeviceTokenAuthenticationHandler.SchemeName });

// Luna Chat (child API: Luna token only; parent API: cookie + Luna permission).
app.MapPost("/api/device/luna/token", async (ClaimsPrincipal user, ParentalDbContext db, LunaTokenService tokens, CancellationToken ct) =>
{
    var device = await DeviceFromClaimsAsync(user, db, ct);
    if (device is null) return Results.Unauthorized();
    try
    {
        var (token, expires) = await tokens.IssueAsync(device, ct);
        return Results.Ok(new { token, expiresUtc = expires });
    }
    catch (InvalidOperationException ex)
    {
        return Results.Json(new { error = ex.Message }, statusCode: StatusCodes.Status403Forbidden);
    }
}).RequireAuthorization(new AuthorizeAttribute { AuthenticationSchemes = DeviceTokenAuthenticationHandler.SchemeName });

// The child can pick Night sky or Moon gray from either Luna or My OpControl.
// The service relays the Helper's choice with the device credential so both apps share it.
app.MapPost("/api/device/luna/theme", async (LunaThemeRequest request, ClaimsPrincipal user, ParentalDbContext db, CancellationToken ct) =>
{
    var device = await DeviceFromClaimsAsync(user, db, ct);
    if (device is null) return Results.Unauthorized();
    if (!LunaThemes.IsValid(request.Theme)) return Results.BadRequest();
    var settings = await db.ChildLunaSettings
        .FirstOrDefaultAsync(s => s.FamilyId == device.FamilyId && s.ChildId == device.ChildId, ct);
    if (settings is null)
    {
        settings = new ChildLunaSettings { FamilyId = device.FamilyId, ChildId = device.ChildId };
        db.ChildLunaSettings.Add(settings);
    }
    settings.Theme = LunaThemes.Normalize(request.Theme);
    settings.UpdatedUtc = DateTime.UtcNow;
    await db.SaveChangesAsync(ct);
    return Results.Ok(new { theme = settings.Theme });
}).RequireAuthorization(new AuthorizeAttribute { AuthenticationSchemes = DeviceTokenAuthenticationHandler.SchemeName });

app.MapPost("/api/dev/luna-token", async (IHostEnvironment environment, IConfiguration configuration,
    ParentalDbContext db, LunaTokenService tokens, CancellationToken ct) =>
{
    if (!LunaDevMode.AllowsTokenEndpoint(environment.IsDevelopment(),
            configuration.GetValue<bool>(LunaFakeMode.ConfigurationKey)))
        return Results.NotFound();

    var device = await db.Devices.Include(d => d.Child).AsNoTracking()
        .Where(d => d.Child != null && d.Child.Name == "Ana")
        .OrderBy(d => d.EnrolledUtc)
        .FirstOrDefaultAsync(ct)
        ?? await db.Devices.AsNoTracking().OrderBy(d => d.EnrolledUtc).FirstOrDefaultAsync(ct);
    if (device is null) return Results.NotFound();
    try
    {
        var (token, expires) = await tokens.IssueAsync(device, ct);
        return Results.Ok(new { token, expiresUtc = expires, child = device.ChildId });
    }
    catch (InvalidOperationException ex)
    {
        return Results.Json(new { error = ex.Message }, statusCode: StatusCodes.Status403Forbidden);
    }
});

app.MapGet("/api/luna/status", async (ClaimsPrincipal user, LunaChatService chat, CancellationToken ct) =>
{
    var context = LunaFromClaims(user);
    return context is null ? Results.Unauthorized() : Results.Ok(await chat.GetStatusAsync(context, ct));
}).RequireAuthorization(new AuthorizeAttribute { AuthenticationSchemes = LunaTokenAuthenticationHandler.SchemeName });

app.MapGet("/api/luna/chats", async (bool? includeHidden, ClaimsPrincipal user, LunaChatService chat, CancellationToken ct) =>
{
    var context = LunaFromClaims(user);
    return context is null
        ? Results.Unauthorized()
        : Results.Ok(await chat.ListChatsAsync(context, includeHidden == true, ct));
}).RequireAuthorization(new AuthorizeAttribute { AuthenticationSchemes = LunaTokenAuthenticationHandler.SchemeName });

app.MapPost("/api/luna/chats", async (LunaCreateChatRequest request, ClaimsPrincipal user, LunaChatService chat, CancellationToken ct) =>
{
    var context = LunaFromClaims(user);
    return context is null ? Results.Unauthorized() : Results.Ok(await chat.CreateChatAsync(context, request.Subject, ct));
}).RequireAuthorization(new AuthorizeAttribute { AuthenticationSchemes = LunaTokenAuthenticationHandler.SchemeName });

app.MapPatch("/api/luna/chats/{chatId:guid}", async (Guid chatId, LunaUpdateChatRequest request, ClaimsPrincipal user, LunaChatService chat, CancellationToken ct) =>
{
    var context = LunaFromClaims(user);
    return context is null ? Results.Unauthorized() : Results.Ok(await chat.UpdateChatAsync(context, chatId, request, ct));
}).RequireAuthorization(new AuthorizeAttribute { AuthenticationSchemes = LunaTokenAuthenticationHandler.SchemeName });

app.MapGet("/api/luna/chats/{chatId:guid}/activity", async (Guid chatId, ClaimsPrincipal user, LunaChatService chat, CancellationToken ct) =>
{
    var context = LunaFromClaims(user);
    return context is null ? Results.Unauthorized() : Results.Ok(await chat.GetActivityAsync(context, chatId, ct));
}).RequireAuthorization(new AuthorizeAttribute { AuthenticationSchemes = LunaTokenAuthenticationHandler.SchemeName });

app.MapGet("/api/luna/chats/{chatId:guid}/messages", async (Guid chatId, ClaimsPrincipal user, LunaChatService chat, CancellationToken ct) =>
{
    var context = LunaFromClaims(user);
    return context is null ? Results.Unauthorized() : Results.Ok(await chat.GetMessagesAsync(context, chatId, ct));
}).RequireAuthorization(new AuthorizeAttribute { AuthenticationSchemes = LunaTokenAuthenticationHandler.SchemeName });

app.MapPost("/api/luna/chats/{chatId:guid}/messages", async (Guid chatId, LunaMessageRequest request, ClaimsPrincipal user, LunaChatService chat, CancellationToken ct) =>
{
    var context = LunaFromClaims(user);
    return context is null ? Results.Unauthorized() : Results.Ok(await chat.SendAsync(context, chatId, request.Text, ct));
}).RequireAuthorization(new AuthorizeAttribute { AuthenticationSchemes = LunaTokenAuthenticationHandler.SchemeName }).RequireRateLimiting("luna");

app.MapPost("/api/luna/more-requests", async (ClaimsPrincipal user, LunaChatService chat, CancellationToken ct) =>
{
    var context = LunaFromClaims(user);
    return context is null ? Results.Unauthorized() : Results.Ok(await chat.CreateMoreRequestAsync(context, ct));
}).RequireAuthorization(new AuthorizeAttribute { AuthenticationSchemes = LunaTokenAuthenticationHandler.SchemeName });

app.MapPost("/api/luna/theme", async (LunaThemeRequest request, ClaimsPrincipal user, LunaChatService chat, CancellationToken ct) =>
{
    var context = LunaFromClaims(user);
    if (context is null) return Results.Unauthorized();
    await chat.SetThemeAsync(context, request.Theme, ct);
    return Results.Ok(new { ok = true });
}).RequireAuthorization(new AuthorizeAttribute { AuthenticationSchemes = LunaTokenAuthenticationHandler.SchemeName });

// Staging-only operator tools (only when Luna:AllowStagingProvider is true).
app.MapGet("/api/staging/luna/pending", async (HttpContext context, LunaStagingOptions staging,
    LunaStagingOperator queue, FamilyScope family, CancellationToken ct) =>
{
    if (!staging.AllowStagingProvider) return Results.NotFound();
    if (!await StagingOperatorAuthorizedAsync(context, staging, family, ct)) return Results.Unauthorized();
    var pending = queue.List().Select(p => new
    {
        id = p.Id,
        childId = p.ChildId,
        child = p.ChildName,
        deviceId = p.DeviceId,
        device = p.DeviceName,
        text = p.Text,
        receivedUtc = p.ReceivedUtc
    }).ToList();
    return Results.Ok(new { pending });
});

app.MapPost("/api/staging/luna/pending/{id:guid}/reply", async (Guid id, LunaStagingReplyRequest request,
    HttpContext context, LunaStagingOptions staging, LunaStagingOperator queue, FamilyScope family, CancellationToken ct) =>
{
    if (!staging.AllowStagingProvider) return Results.NotFound();
    if (!await StagingOperatorAuthorizedAsync(context, staging, family, ct)) return Results.Unauthorized();
    var text = (request.Text ?? "").Trim();
    if (text.Length == 0) return Results.BadRequest(new { error = "Text is required" });
    if (text.Length > 2000) text = text[..2000];
    return queue.TryReply(id, text)
        ? Results.Ok(new { ok = true, id })
        : Results.NotFound(new { error = "Pending message not found" });
});

async Task<bool> StagingOperatorAuthorizedAsync(HttpContext context, LunaStagingOptions staging, FamilyScope family,
    CancellationToken ct)
{
    if (LunaStagingOperatorAuth.HasValidBearer(context, staging)) return true;
    if (context.User.Identity?.IsAuthenticated != true) return false;
    if (context.User.FindFirst(ParentalClaims.ServerAdmin)?.Value == "true") return true;
    try
    {
        await family.RequireAsync(ParentPermissions.Luna, ct);
        return true;
    }
    catch
    {
        return false;
    }
}

app.MapPost("/api/luna/games/results", async (LunaGameResultRequest request, ClaimsPrincipal user, LunaGameService games, CancellationToken ct) =>
{
    var context = LunaFromClaims(user);
    return context is null ? Results.Unauthorized() : Results.Ok(await games.RecordResultAsync(context, request, ct));
}).RequireAuthorization(new AuthorizeAttribute { AuthenticationSchemes = LunaTokenAuthenticationHandler.SchemeName });

app.MapPost("/api/luna/games/ask", async (LunaGameAskRequest request, ClaimsPrincipal user, LunaGameService games, CancellationToken ct) =>
{
    var context = LunaFromClaims(user);
    return context is null ? Results.Unauthorized() : Results.Ok(await games.AskAsync(context, request, ct));
}).RequireAuthorization(new AuthorizeAttribute { AuthenticationSchemes = LunaTokenAuthenticationHandler.SchemeName }).RequireRateLimiting("luna");

app.MapGet("/api/luna/settings", async (FamilyScope family, LunaSettingsService luna, CancellationToken ct) =>
{
    var access = await family.AccessAsync(ct);
    if (!access.IsOwner) throw new PermissionDeniedException(AppText.Get("Error.OwnerLunaSettings"));
    return Results.Ok(await luna.GetAsync(family.FamilyId, ct));
}).RequireAuthorization();

app.MapPost("/api/luna/settings", async (LunaSettingsRequest request, HttpContext context, IAntiforgery antiforgery, FamilyScope family, LunaSettingsService luna, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    var access = await family.AccessAsync(ct);
    if (!access.IsOwner) throw new PermissionDeniedException(AppText.Get("Error.OwnerLunaSettings"));
    return Results.Ok(await luna.SaveAsync(family.FamilyId, request, ct));
}).RequireAuthorization();

app.MapPost("/api/luna/settings/test", async (HttpContext context, IAntiforgery antiforgery, FamilyScope family, LunaSettingsService luna, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    var access = await family.AccessAsync(ct);
    if (!access.IsOwner) throw new PermissionDeniedException(AppText.Get("Error.OwnerLunaSettings"));
    return Results.Ok(await luna.TestAsync(family.FamilyId, ct));
}).RequireAuthorization();

app.MapGet("/api/children/{childId:guid}/luna", async (Guid childId, FamilyScope family, LunaParentService luna, CancellationToken ct) =>
{
    await family.RequireAsync(ParentPermissions.Luna, ct);
    return Results.Ok(await luna.GetChildAsync(family.FamilyId, childId, ct));
}).RequireAuthorization();

app.MapPost("/api/children/{childId:guid}/luna", async (Guid childId, ChildLunaRequest request, HttpContext context, IAntiforgery antiforgery, FamilyScope family, LunaParentService luna, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    await family.RequireAsync(ParentPermissions.Luna, ct);
    return Results.Ok(await luna.SaveChildAsync(family.FamilyId, family.ParentId, childId, request, ct));
}).RequireAuthorization();

app.MapGet("/api/children/{childId:guid}/luna/games", async (Guid childId, FamilyScope family, LunaGameService games, CancellationToken ct) =>
{
    await family.RequireAsync(ParentPermissions.Luna, ct);
    return Results.Ok(await games.SummaryAsync(family.FamilyId, childId, ct));
}).RequireAuthorization();

app.MapGet("/api/children/{childId:guid}/luna/games/results", async (Guid childId, FamilyScope family, LunaGameService games, CancellationToken ct) =>
{
    await family.RequireAsync(ParentPermissions.Luna, ct);
    return Results.Ok(await games.RecentAsync(family.FamilyId, childId, ct));
}).RequireAuthorization();

app.MapGet("/api/children/{childId:guid}/luna/chats", async (Guid childId, FamilyScope family, LunaParentService luna, CancellationToken ct) =>
{
    await family.RequireAsync(ParentPermissions.Luna, ct);
    return Results.Ok(await luna.ListChatsAsync(family.FamilyId, childId, ct));
}).RequireAuthorization();

app.MapGet("/api/children/{childId:guid}/luna/chats/{chatId:guid}", async (Guid childId, Guid chatId, FamilyScope family, LunaParentService luna, CancellationToken ct) =>
{
    await family.RequireAsync(ParentPermissions.Luna, ct);
    return Results.Ok(await luna.GetChatAsync(family.FamilyId, childId, chatId, ct));
}).RequireAuthorization();

app.MapPost("/api/children/{childId:guid}/luna/chats/{chatId:guid}/delete", async (Guid childId, Guid chatId, HttpContext context, IAntiforgery antiforgery, FamilyScope family, LunaParentService luna, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    await family.RequireAsync(ParentPermissions.Luna, ct);
    var deleted = await luna.DeleteChatAsync(family.FamilyId, childId, chatId, ct);
    return Results.Ok(new { ok = true, chats = deleted.Chats, messages = deleted.Messages });
}).RequireAuthorization();

app.MapPost("/api/children/{childId:guid}/luna/clear", async (Guid childId, HttpContext context, IAntiforgery antiforgery, FamilyScope family, LunaParentService luna, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    await family.RequireAsync(ParentPermissions.Luna, ct);
    var deleted = await luna.ClearAsync(family.FamilyId, childId, ct);
    return Results.Ok(new { ok = true, chats = deleted.Chats, messages = deleted.Messages });
}).RequireAuthorization();

app.MapPost("/api/children/{childId:guid}/luna/messages/{messageId:guid}/review", async (Guid childId, Guid messageId, LunaReviewRequest request, HttpContext context, IAntiforgery antiforgery, FamilyScope family, LunaParentService luna, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    await family.RequireAsync(ParentPermissions.Luna, ct);
    return Results.Ok(await luna.ReviewAsync(family.FamilyId, childId, messageId, family.ParentId, request.MarkedFine, ct));
}).RequireAuthorization();

app.MapPost("/api/children/{childId:guid}/luna/extra", async (Guid childId, LunaGrantExtraRequest request, HttpContext context, IAntiforgery antiforgery, FamilyScope family, LunaParentService luna, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    await family.RequireAsync(ParentPermissions.Luna, ct);
    var left = await luna.GrantExtraAsync(family.FamilyId, childId, family.ParentId, request.Amount, ct);
    return Results.Ok(new { ok = true, messagesLeftToday = left });
}).RequireAuthorization();

app.MapGet("/api/children/{childId:guid}/luna/requests", async (Guid childId, FamilyScope family, LunaParentService luna, CancellationToken ct) =>
{
    await family.RequireAsync(ParentPermissions.Luna, ct);
    return Results.Ok(await luna.ListRequestsAsync(family.FamilyId, childId, ct));
}).RequireAuthorization();

app.MapPost("/api/children/{childId:guid}/luna/more-requests/{requestId:guid}/dismiss", async (Guid childId, Guid requestId, HttpContext context, IAntiforgery antiforgery, FamilyScope family, LunaParentService luna, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    await family.RequireAsync(ParentPermissions.Luna, ct);
    await luna.DismissRequestAsync(family.FamilyId, childId, requestId, family.ParentId, ct);
    return Results.Ok(new { ok = true });
}).RequireAuthorization();

app.MapGet("/api/children/{childId:guid}/luna/profile", async (Guid childId, FamilyScope family, LunaParentService luna, CancellationToken ct) =>
{
    await family.RequireAsync(ParentPermissions.Luna, ct);
    return Results.Ok(await luna.GetProfileAsync(family.FamilyId, childId, ct));
}).RequireAuthorization();

app.MapPost("/api/children/{childId:guid}/luna/profile", async (Guid childId, LunaProfileRequest request, HttpContext context, IAntiforgery antiforgery, FamilyScope family, LunaParentService luna, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    await family.RequireAsync(ParentPermissions.Luna, ct);
    return Results.Ok(await luna.SaveProfileAsync(family.FamilyId, childId, family.ParentId, request.Text, ct));
}).RequireAuthorization();

app.MapGet("/api/children/{childId:guid}/luna/usage", async (Guid childId, FamilyScope family, LunaParentService luna, CancellationToken ct) =>
{
    await family.RequireAsync(ParentPermissions.Luna, ct);
    return Results.Ok(await luna.GetUsageAsync(family.FamilyId, childId, ct));
}).RequireAuthorization();

app.MapGet("/api/alert-preferences", async (FamilyScope family, AlertService alerts, CancellationToken ct) =>
{
    var access = await family.AccessAsync(ct);
    if (!access.IsOwner) throw new PermissionDeniedException(AppText.Get("Error.OwnerAlertControls"));
    return Results.Ok(AlertService.ToDto(await alerts.EnsurePreferenceAsync(family.FamilyId, ct)));
}).RequireAuthorization();

app.MapPut("/api/alert-preferences", async (AlertPreferencesDto request, HttpContext context, IAntiforgery antiforgery, FamilyScope family, AlertService alerts, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    var access = await family.AccessAsync(ct);
    if (!access.IsOwner) throw new PermissionDeniedException(AppText.Get("Error.OwnerAlertControls"));
    await alerts.SavePreferenceAsync(family.FamilyId, request, ct);
    return Results.Ok(new { ok = true });
}).RequireAuthorization();

app.MapGet("/api/parents", async (FamilyScope family, TeamService team, CancellationToken ct) =>
{
    var access = await family.AccessAsync(ct);
    if (!access.IsOwner) throw new PermissionDeniedException(AppText.Get("Error.OwnerManageParents"));
    return Results.Ok(await team.ListAsync(family.FamilyId, ct));
}).RequireAuthorization();

app.MapPut("/api/parents/{parentId:guid}/permissions", async (Guid parentId, ParentPermissionsRequest request, HttpContext context, IAntiforgery antiforgery, FamilyScope family, TeamService team, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    var access = await family.AccessAsync(ct);
    if (!access.IsOwner) throw new PermissionDeniedException(AppText.Get("Error.OwnerChangePermissions"));
    try
    {
        await team.SetPermissionsAsync(family.FamilyId, parentId, request.Permissions, ct);
        return Results.Ok(new { ok = true });
    }
    catch (InvalidOperationException ex) { return Results.BadRequest(new { error = ex.Message }); }
}).RequireAuthorization();

app.MapDelete("/api/parents/{parentId:guid}", async (Guid parentId, HttpContext context, IAntiforgery antiforgery, FamilyScope family, TeamService team, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    var access = await family.AccessAsync(ct);
    if (!access.IsOwner) throw new PermissionDeniedException(AppText.Get("Error.OwnerRemoveParents"));
    try
    {
        await team.RemoveAsync(family.FamilyId, parentId, access.ParentId, ct);
        return Results.Ok(new { ok = true });
    }
    catch (InvalidOperationException ex) { return Results.BadRequest(new { error = ex.Message }); }
}).RequireAuthorization();

app.MapGet("/api/invitations", async (FamilyScope family, InvitationService invites, CancellationToken ct) =>
{
    var access = await family.AccessAsync(ct);
    if (!access.IsOwner) throw new PermissionDeniedException(AppText.Get("Error.OwnerManageInvitations"));
    return Results.Ok(await invites.ListForFamilyAsync(family.FamilyId, ct));
}).RequireAuthorization();

app.MapPost("/api/invitations/co-parent", async (CoParentInviteRequest request, HttpContext context, IAntiforgery antiforgery, FamilyScope family, InvitationService invites, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    var access = await family.AccessAsync(ct);
    if (!access.IsOwner) throw new PermissionDeniedException(AppText.Get("Error.OwnerInviteParents"));
    try
    {
        var created = await invites.CreateCoParentAsync(family.FamilyId, access.ParentId, request.Email, request.Permissions, ct);
        return Results.Ok(created);
    }
    catch (InvitationException ex) { return Results.BadRequest(new { error = ex.Message }); }
}).RequireAuthorization().RequireRateLimiting("invite");

app.MapPost("/api/invitations/{id:guid}/revoke", async (Guid id, HttpContext context, IAntiforgery antiforgery, FamilyScope family, InvitationService invites, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    var access = await family.AccessAsync(ct);
    if (!access.IsOwner) throw new PermissionDeniedException(AppText.Get("Error.OwnerManageInvitations"));
    var ok = await invites.RevokeAsync(id, family.FamilyId, ct);
    return ok ? Results.Ok(new { ok = true }) : Results.NotFound(new { error = AppText.Get("Error.InvitationNotFound") });
}).RequireAuthorization();

app.MapPost("/api/invitations/{id:guid}/resend", async (Guid id, HttpContext context, IAntiforgery antiforgery, FamilyScope family, InvitationService invites, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    var access = await family.AccessAsync(ct);
    if (!access.IsOwner) throw new PermissionDeniedException(AppText.Get("Error.OwnerManageInvitations"));
    var result = await invites.ResendAsync(id, family.FamilyId, ct);
    return result.Ok ? Results.Ok(new { ok = true, emailSent = result.EmailSent, warning = result.Error }) : Results.BadRequest(new { error = result.Error });
}).RequireAuthorization().RequireRateLimiting("invite");

app.MapGet("/api/server/families", async (FamilyScope family, ServerAdminService admin, CancellationToken ct) =>
{
    var access = await family.AccessAsync(ct);
    if (!access.IsServerAdmin) throw new PermissionDeniedException(AppText.Get("Error.ServerAdminOnly"));
    return Results.Ok(await admin.ListFamiliesAsync(ct));
}).RequireAuthorization();

app.MapPost("/api/server/families/{familyId:guid}/{action}", async (Guid familyId, string action, HttpContext context, IAntiforgery antiforgery, FamilyScope family, ServerAdminService admin, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    var access = await family.AccessAsync(ct);
    if (!access.IsServerAdmin) throw new PermissionDeniedException(AppText.Get("Error.ServerAdminOnly"));
    try
    {
        switch (action.ToLowerInvariant())
        {
            case "suspend":
                await admin.SetStatusAsync(familyId, FamilyStatus.Suspended, access.ParentId, access.DisplayName, ct);
                return Results.Ok(new { ok = true });
            case "reactivate":
                await admin.SetStatusAsync(familyId, FamilyStatus.Active, access.ParentId, access.DisplayName, ct);
                return Results.Ok(new { ok = true });
            default:
                return Results.BadRequest(new { error = AppText.Get("Error.UnknownAction") });
        }
    }
    catch (InvalidOperationException ex) { return Results.BadRequest(new { error = ex.Message }); }
}).RequireAuthorization();

app.MapPost("/api/server/families/{familyId:guid}/purge", async (Guid familyId, DeleteFamilyRequest request, HttpContext context, IAntiforgery antiforgery, FamilyScope family, ServerAdminService admin, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    var access = await family.AccessAsync(ct);
    if (!access.IsServerAdmin) throw new PermissionDeniedException(AppText.Get("Error.ServerAdminOnly"));
    if (!string.Equals(request.Confirmation?.Trim(), request.FamilyName?.Trim(), StringComparison.Ordinal))
        return Results.BadRequest(new { error = AppText.Get("Error.ConfirmFamilyName") });
    try
    {
        await admin.DeleteFamilyAsync(familyId, access.ParentId, access.DisplayName, ct);
        return Results.Ok(new { ok = true });
    }
    catch (InvalidOperationException ex) { return Results.BadRequest(new { error = ex.Message }); }
}).RequireAuthorization();

app.MapGet("/api/server/invitations", async (FamilyScope family, InvitationService invites, CancellationToken ct) =>
{
    var access = await family.AccessAsync(ct);
    if (!access.IsServerAdmin) throw new PermissionDeniedException(AppText.Get("Error.ServerAdminOnly"));
    return Results.Ok(await invites.ListAllPendingAsync(ct));
}).RequireAuthorization();

app.MapPost("/api/server/invitations", async (ServerInviteRequest request, HttpContext context, IAntiforgery antiforgery, FamilyScope family, InvitationService invites, ServerAdminService admin, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    var access = await family.AccessAsync(ct);
    if (!access.IsServerAdmin) throw new PermissionDeniedException(AppText.Get("Error.ServerAdminOnly"));
    try
    {
        var created = await invites.CreateFamilyInviteAsync(access.ParentId, request.Email, request.FamilyName, ct);
        await admin.AuditAsync(access.ParentId, access.DisplayName, "family.invite", null, request.Email ?? "link-only", ct);
        return Results.Ok(created);
    }
    catch (InvitationException ex) { return Results.BadRequest(new { error = ex.Message }); }
}).RequireAuthorization().RequireRateLimiting("invite");

app.MapPost("/api/server/invitations/{id:guid}/revoke", async (Guid id, HttpContext context, IAntiforgery antiforgery, FamilyScope family, InvitationService invites, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    var access = await family.AccessAsync(ct);
    if (!access.IsServerAdmin) throw new PermissionDeniedException(AppText.Get("Error.ServerAdminOnly"));
    var ok = await invites.RevokeAsync(id, null, ct);
    return ok ? Results.Ok(new { ok = true }) : Results.NotFound(new { error = AppText.Get("Error.InvitationNotFound") });
}).RequireAuthorization();

app.MapPost("/api/server/invitations/{id:guid}/resend", async (Guid id, HttpContext context, IAntiforgery antiforgery, FamilyScope family, InvitationService invites, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    var access = await family.AccessAsync(ct);
    if (!access.IsServerAdmin) throw new PermissionDeniedException(AppText.Get("Error.ServerAdminOnly"));
    var result = await invites.ResendAsync(id, null, ct);
    return result.Ok ? Results.Ok(new { ok = true, emailSent = result.EmailSent, warning = result.Error }) : Results.BadRequest(new { error = result.Error });
}).RequireAuthorization().RequireRateLimiting("invite");

app.MapGet("/api/server/smtp", async (FamilyScope family, EmailSender email, CancellationToken ct) =>
{
    var access = await family.AccessAsync(ct);
    if (!access.IsServerAdmin) throw new PermissionDeniedException(AppText.Get("Error.ServerAdminOnly"));
    var settings = await email.EnsureSettingsAsync(ct);
    return Results.Ok(new { host = settings.SmtpHost, port = settings.SmtpPort, useSsl = settings.SmtpUseSsl,
        username = settings.SmtpUsername, fromAddress = settings.FromAddress, fromName = settings.FromName,
        hasPassword = !string.IsNullOrWhiteSpace(settings.SmtpPasswordProtected) });
}).RequireAuthorization();

app.MapPut("/api/server/smtp", async (ServerSmtpRequest request, HttpContext context, IAntiforgery antiforgery, FamilyScope family, EmailSender email, ServerAdminService admin, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    var access = await family.AccessAsync(ct);
    if (!access.IsServerAdmin) throw new PermissionDeniedException(AppText.Get("Error.ServerAdminOnly"));
    await email.SaveSettingsAsync(request.Host, request.Port, request.UseSsl, request.Username, request.Password, request.FromAddress, request.FromName, ct);
    await admin.AuditAsync(access.ParentId, access.DisplayName, "server.smtp.update", null, request.Host, ct);
    return Results.Ok(new { ok = true });
}).RequireAuthorization();

app.MapGet("/api/server/audit", async (FamilyScope family, ServerAdminService admin, CancellationToken ct) =>
{
    var access = await family.AccessAsync(ct);
    if (!access.IsServerAdmin) throw new PermissionDeniedException(AppText.Get("Error.ServerAdminOnly"));
    return Results.Ok(await admin.RecentAuditAsync(100, ct));
}).RequireAuthorization();

app.MapGet("/api/remote/camera-consent", async (FamilyScope family, CameraConsentService consent, CancellationToken ct) =>
{
    await family.RequireAsync(ParentPermissions.RemoteView, ct);
    return Results.Ok(await consent.StatusAsync(family.ParentId, ct));
}).RequireAuthorization();

app.MapPost("/api/remote/camera-consent", async (CameraConsentAcceptRequest request, HttpContext context, IAntiforgery antiforgery, FamilyScope family, CameraConsentService consent, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    await family.RequireAsync(ParentPermissions.RemoteView, ct);
    if (!request.Accepted || request.Version != CameraConsentService.CurrentVersion)
        return Results.BadRequest(new { error = AppText.Get("Error.CameraConsentNotAccepted") });
    await consent.AcceptAsync(family.FamilyId, family.ParentId,
        context.Connection.RemoteIpAddress?.ToString(), context.Request.Headers.UserAgent.ToString(), ct);
    return Results.Ok(await consent.StatusAsync(family.ParentId, ct));
}).RequireAuthorization();

app.MapPost("/api/remote/sessions", async (RemoteSessionCreateRequest request, HttpContext context, IAntiforgery antiforgery, FamilyScope family, RemoteSessionService remote, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    await family.RequireAsync(ParentPermissions.RemoteView, ct);
    try
    {
        var created = await remote.CreateAsync(family.FamilyId, family.ParentId, request.DeviceId, request.Kind, ct, request.Facing);
        return Results.Ok(created);
    }
    catch (InvalidOperationException ex) { return Results.BadRequest(new { error = ex.Message }); }
}).RequireAuthorization().RequireRateLimiting("remote");

app.MapPost("/api/remote/sessions/{sessionId:guid}/camera", async (Guid sessionId, RemoteCameraFacingRequest request, HttpContext context, IAntiforgery antiforgery, FamilyScope family, RemoteSessionService remote, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    await family.RequireAsync(ParentPermissions.RemoteView, ct);
    var ok = await remote.SwitchCameraAsync(sessionId, family.FamilyId, request.Facing, ct);
    return ok ? Results.Ok(new { ok = true }) : Results.NotFound();
}).RequireAuthorization().RequireRateLimiting("remote");

app.MapPost("/api/remote/sessions/{sessionId:guid}/stop", async (Guid sessionId, HttpContext context, IAntiforgery antiforgery, FamilyScope family, RemoteSessionService remote, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    await family.RequireAsync(ParentPermissions.RemoteView, ct);
    await remote.StopAsync(sessionId, family.FamilyId, "parent-stopped", ct);
    return Results.Ok(new { ok = true });
}).RequireAuthorization();

app.MapGet("/ws/remote/{sessionId:guid}", async (HttpContext context, Guid sessionId, FamilyScope family, ParentalDbContext db, RemoteSessionRegistry registry, CancellationToken ct) =>
{
    if (!context.WebSockets.IsWebSocketRequest)
    {
        context.Response.StatusCode = StatusCodes.Status400BadRequest;
        return;
    }
    var session = await db.RemoteSessions.AsNoTracking().FirstOrDefaultAsync(s => s.Id == sessionId && s.FamilyId == family.FamilyId, ct);
    if (session is null || session.Status == RemoteSessionStatus.Ended)
    {
        context.Response.StatusCode = StatusCodes.Status404NotFound;
        return;
    }
    await family.RequireAsync(ParentPermissions.RemoteView, ct);
    using var socket = await context.WebSockets.AcceptWebSocketAsync();
    await registry.AttachParentAsync(sessionId, socket, ct);
}).RequireAuthorization();

app.MapGet("/ws/device-remote/{sessionId:guid}", async (HttpContext context, Guid sessionId, ClaimsPrincipal user, ParentalDbContext db, RemoteSessionRegistry registry, CancellationToken ct) =>
{
    if (!context.WebSockets.IsWebSocketRequest)
    {
        context.Response.StatusCode = StatusCodes.Status400BadRequest;
        return;
    }
    var value = user.FindFirstValue(ParentalClaims.DeviceId);
    if (!Guid.TryParse(value, out var deviceId))
    {
        context.Response.StatusCode = StatusCodes.Status401Unauthorized;
        return;
    }
    var session = await db.RemoteSessions.AsNoTracking().FirstOrDefaultAsync(s => s.Id == sessionId && s.DeviceId == deviceId, ct);
    if (session is null || session.Status == RemoteSessionStatus.Ended)
    {
        context.Response.StatusCode = StatusCodes.Status404NotFound;
        return;
    }
    using var socket = await context.WebSockets.AcceptWebSocketAsync();
    await registry.AttachDeviceAsync(sessionId, socket, ct);
}).RequireAuthorization(new AuthorizeAttribute { AuthenticationSchemes = DeviceTokenAuthenticationHandler.SchemeName });

app.MapPost("/api/devices/{deviceId:guid}/notices", async (Guid deviceId, DeviceNoticeRequest request, HttpContext context, IAntiforgery antiforgery, FamilyScope family, ParentalDbContext db, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    var access = await family.AccessAsync(ct);
    if (!access.IsOwner) throw new PermissionDeniedException(AppText.Get("Error.OwnerNotice"));
    var device = await db.Devices.FirstOrDefaultAsync(d => d.Id == deviceId && d.FamilyId == family.FamilyId, ct);
    if (device is null) return Results.NotFound(new { error = AppText.Get("Error.DeviceNotFoundFamily") });
    device.ScreenNoticeEnabled = request.ScreenNotice;
    device.CameraNoticeEnabled = request.CameraNotice;
    device.HasCameraLightOrShutter = request.HasCameraLightOrShutter;
    db.OverrideEvents.Add(new OverrideEvent
    {
        FamilyId = family.FamilyId,
        ChildId = device.ChildId,
        DeviceId = device.Id,
        CreatedByParentId = access.ParentId,
        Option = "remote-notice-changed",
        Detail = $"{device.Name}|{(request.ScreenNotice ? "1" : "0")}|{(request.CameraNotice ? "1" : "0")}|{(request.HasCameraLightOrShutter ? "1" : "0")}",
        CreatedUtc = DateTime.UtcNow
    });
    await db.SaveChangesAsync(ct);
    return Results.Ok(new { ok = true });
}).RequireAuthorization();

app.MapPost("/api/devices/{deviceId:guid}/timezone", async (Guid deviceId, DeviceTimeZoneRequest request, HttpContext context, IAntiforgery antiforgery, FamilyScope family, ParentalDbContext db, CancellationToken ct) =>
{
    await antiforgery.ValidateRequestAsync(context);
    await family.RequireAsync(ParentPermissions.ManageDevices, ct);
    var device = await db.Devices.FirstOrDefaultAsync(d => d.Id == deviceId && d.FamilyId == family.FamilyId, ct);
    if (device is null) return Results.NotFound(new { error = AppText.Get("Error.DeviceNotFoundFamily") });
    DeviceTimeZonePolicy.ApplyOverride(device, request.TimeZoneId);
    await db.SaveChangesAsync(ct);
    return Results.Ok(new { ok = true, timeZoneId = device.TimeZoneId, overrideId = device.TimeZoneOverrideId });
}).RequireAuthorization();

if (lunaStaging.AllowStagingProvider)
    app.Logger.LogWarning("Luna staging simulated provider is ENABLED (Luna:AllowStagingProvider=true).");

app.Run();

static string? GetArgument(string[] args, string name)
{
    for (var i = 0; i < args.Length; i++)
        if (string.Equals(args[i], name, StringComparison.OrdinalIgnoreCase) && i + 1 < args.Length)
            return args[i + 1];
    return null;
}

static async Task<Device?> DeviceFromClaimsAsync(ClaimsPrincipal user, ParentalDbContext db, CancellationToken ct)
{
    var value = user.FindFirstValue(ParentalClaims.DeviceId);
    if (!Guid.TryParse(value, out var deviceId)) return null;
    return await db.Devices.FirstOrDefaultAsync(d => d.Id == deviceId && !d.IsRevoked, ct);
}

static LunaTokenContext? LunaFromClaims(ClaimsPrincipal user)
{
    if (!Guid.TryParse(user.FindFirstValue(ParentalClaims.FamilyId), out var familyId)
        || !Guid.TryParse(user.FindFirstValue(ParentalClaims.ChildId), out var childId)
        || !Guid.TryParse(user.FindFirstValue(ParentalClaims.DeviceId), out var deviceId)
        || !Guid.TryParse(user.FindFirstValue(ParentalClaims.LunaToken), out var tokenId))
        return null;
    return new LunaTokenContext(tokenId, familyId, childId, deviceId, DateTime.MaxValue);
}

public sealed record BonusRequest(int Minutes);
public sealed record DeviceLockRequest(int? Minutes = null, DateTime? UntilUtc = null);
public sealed record FocusRequest(int? Minutes = null, DateTime? UntilUtc = null);
public sealed record WebsiteRuleRequest(string Domain, bool Blocked, RuleMode Mode, Guid? ScheduleId);
public sealed record AppRuleRequest(string Identity, string DisplayName, string? Publisher, bool Blocked, RuleMode Mode, Guid? ScheduleId);
public sealed record CategoryToggleRequest(bool Enabled);
public sealed record EnrollmentCodeRequest(Guid ChildId);
public sealed record PinRequest(string Pin);
public sealed record ScreenTimeLimitRequest(bool Enabled, bool SpokenWarnings, int Monday, int Tuesday, int Wednesday, int Thursday, int Friday, int Saturday, int Sunday);
public sealed record AppLimitRequest(string Identity, string DisplayName, string? Publisher, int? Minutes, bool AlwaysAllowed);
public sealed record ParentPermissionsRequest(ParentPermissions Permissions);
public sealed record CoParentInviteRequest(string? Email, ParentPermissions Permissions);
public sealed record ServerInviteRequest(string? Email, string? FamilyName);
public sealed record DeleteFamilyRequest(string? FamilyName, string? Confirmation);
public sealed record ServerSmtpRequest(string? Host, int Port, bool UseSsl, string? Username, string? Password, string? FromAddress, string? FromName);
public sealed record DeviceTimeZoneRequest(string? TimeZoneId);
public sealed record DeviceNoticeRequest(bool ScreenNotice, bool CameraNotice, bool HasCameraLightOrShutter);
public sealed record RemoteSessionCreateRequest(Guid DeviceId, RemoteSessionKind Kind, string? Facing = null);

public sealed record RemoteCameraFacingRequest(string? Facing);
public sealed record CameraConsentAcceptRequest(bool Accepted, int Version);
