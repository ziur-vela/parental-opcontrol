// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using Microsoft.AspNetCore.SignalR.Client;
using OpControl.Parental.Contracts;
using OpControl.Parental.Localization;

namespace OpControl.Parental.Client;

public sealed class Worker : BackgroundService
{
    private readonly ILogger<Worker> _logger;
    private readonly EnrollmentClient _enrollment;
    private readonly CredentialStore _credentials;
    private readonly DeviceStateStore _deviceStates;
    private readonly LockRuntime _runtime;
    private readonly OverrideSync _overrides;
    private readonly CategoryCache _categories;
    private readonly ClientSettings _settings;
    private readonly UpdateService _updates;
    private readonly TaskManagerPolicy _policy;
    private readonly BrowserPolicyService _browser;
    private readonly RemoteRelayService _remote;
    private readonly MessageSyncService _messages;
    private readonly ChildSummarySyncService _summary;
    private readonly PowerCommandService _power;
    private readonly SystemMetricsCollector _metricsCollector = new();
    private DeviceCredential? _credential;
    private ClientOptions _options = new();
    private volatile bool _fastMetrics;
    private DateTime _lastMetricsSentUtc = DateTime.MinValue;
    private string ClientVersion => typeof(Worker).Assembly.GetName().Version?.ToString(3) ?? "0.13.1";

    private readonly IServiceProvider _serviceProvider;

    public Worker(
        ILogger<Worker> logger,
        EnrollmentClient enrollment,
        CredentialStore credentials,
        DeviceStateStore deviceStates,
        LockRuntime runtime,
        OverrideSync overrides,
        CategoryCache categories,
        ClientSettings settings,
        UpdateService updates,
        TaskManagerPolicy policy,
        BrowserPolicyService browser,
        RemoteRelayService remote,
        MessageSyncService messages,
        ChildSummarySyncService summary,
        PowerCommandService power,
        IServiceProvider serviceProvider)
    {
        _serviceProvider = serviceProvider;
        _logger = logger;
        _enrollment = enrollment;
        _credentials = credentials;
        _deviceStates = deviceStates;
        _runtime = runtime;
        _overrides = overrides;
        _categories = categories;
        _settings = settings;
        _updates = updates;
        _policy = policy;
        _browser = browser;
        _remote = remote;
        _messages = messages;
        _summary = summary;
        _power = power;
    }

    protected override async Task ExecuteAsync(CancellationToken stoppingToken)
    {
        ClientPaths.EnsureDirectoriesWithAcl();
        WritePresence(false);
        CheckPreviousShutdown();
        _options = ClientOptions.Load();
        MsiConfig.Apply(_options);
        _settings.Value = _options;
        if (string.IsNullOrWhiteSpace(_options.MonitoredAccount))
        {
            _logger.LogError("No monitored Windows account is configured. Reinstall and choose the account to protect.");
            return;
        }
        _logger.LogInformation("OpControl Parental client starting; server {Server}, monitored account {Account}", _options.ServerUrl, _options.MonitoredAccount);

        var cached = _deviceStates.Load();
        if (cached is not null)
        {
            Loc.SetLanguage(cached.Language);
            _runtime.ApplyServerState(cached);
            MicrosoftBackgroundPolicy.Apply(cached.ReduceMicrosoftBackground, _logger, "service start");
            _logger.LogInformation("Loaded cached device state for child {ChildId}", cached.ChildId);
        }

        var runtime = _runtime.Current;
        if (runtime is null || !runtime.IsLocked)
        {
            _policy.Restore(_options.MonitoredAccount);
            _logger.LogInformation("Task Manager policy restored after service start (device not locked)");
        }

        _ = WatchdogAsync(stoppingToken);
        while (!stoppingToken.IsCancellationRequested)
        {
            _lastLoopTickUtc = DateTime.UtcNow;
            try
            {
                if (!await EnsureCredentialAsync(stoppingToken))
                {
                    await Task.Delay(TimeSpan.FromSeconds(30), stoppingToken);
                    continue;
                }
                await RunConnectionAsync(stoppingToken);
            }
            catch (OperationCanceledException) when (stoppingToken.IsCancellationRequested)
            {
                break;
            }
            catch (Exception ex)
            {
                _logger.LogError(ex, "Client loop failed; retrying in 15 seconds");
                try { await Task.Delay(TimeSpan.FromSeconds(15), stoppingToken); }
                catch (OperationCanceledException) { break; }
            }
        }
    }

    private void CheckPreviousShutdown()
    {
        try
        {
            if (!File.Exists(ClientPaths.TamperBaselineFile))
            {
                File.WriteAllText(ClientPaths.TamperBaselineFile, DateTime.UtcNow.ToString("o"));
                if (File.Exists(ClientPaths.CleanShutdownFile)) File.Delete(ClientPaths.CleanShutdownFile);
                return;
            }
            if (File.Exists(ClientPaths.CleanShutdownFile))
            {
                File.Delete(ClientPaths.CleanShutdownFile);
                return;
            }
            if (File.Exists(ClientPaths.CredentialFile))
                QueueTamper("service-stopped", "");
        }
        catch (Exception ex)
        {
            _logger.LogDebug(ex, "Could not evaluate previous shutdown state");
        }
    }

    private static void WritePresence(bool online)
    {
        try
        {
            Directory.CreateDirectory(ClientPaths.PublicDirectory);
            var temp = ClientPaths.OnlineFile + ".tmp";
            File.WriteAllText(temp, System.Text.Json.JsonSerializer.Serialize(new { online, utc = DateTime.UtcNow }));
            File.Move(temp, ClientPaths.OnlineFile, overwrite: true);
        }
        catch { }
    }

    private void QueueTamper(string kind, string detail)
    {
        try
        {
            var dataSync = GetService<DataSyncService>();
            dataSync?.QueueTamper(new TamperEventDto(kind, detail, DateTime.UtcNow));
        }
        catch { }
    }

    private T? GetService<T>() where T : class => _serviceProvider.GetService(typeof(T)) as T;

    private async Task<bool> EnsureCredentialAsync(CancellationToken ct)
    {
        if (_credential is { } existing && existing.IsUsable)
            return true;

        _credential = _credentials.Load();
        if (_credential is { } loaded && loaded.IsUsable)
            return true;

        if (string.IsNullOrWhiteSpace(_options.EnrollmentCode))
        {
            _logger.LogError("No device credential and no enrollment code in {Config}", ClientPaths.ConfigFile);
            return false;
        }

        var result = await _enrollment.EnrollAsync(_options, _options.EnrollmentCode!, ct);
        _credential = new DeviceCredential
        {
            DeviceId = result.DeviceId,
            Credential = result.Credential,
            ExpiresUtc = result.CredentialExpiresUtc
        };
        _credentials.Save(_credential);
        _options.EnrollmentCode = null;
        _options.SaveWithoutCode();
        _logger.LogInformation("Device credential stored for {DeviceId}", result.DeviceId);
        return true;
    }

    private async Task RunConnectionAsync(CancellationToken stoppingToken)
    {
        var credential = _credential!;
        await _overrides.SyncPendingAsync(_options, stoppingToken);

        var connection = new HubConnectionBuilder()
            .WithUrl($"{_options.ServerUrl.TrimEnd('/')}/hubs/device", options =>
            {
                options.AccessTokenProvider = () => Task.FromResult<string?>(_credential?.Credential);
                options.Transports = Microsoft.AspNetCore.Http.Connections.HttpTransportType.WebSockets;
            })
            .WithAutomaticReconnect(new[]
            {
                TimeSpan.Zero,
                TimeSpan.FromSeconds(2),
                TimeSpan.FromSeconds(5),
                TimeSpan.FromSeconds(10),
                TimeSpan.FromSeconds(15),
                TimeSpan.FromSeconds(30)
            })
            .Build();

        connection.KeepAliveInterval = TimeSpan.FromSeconds(15);
        connection.ServerTimeout = TimeSpan.FromSeconds(60);

        connection.On<UpdateInfoDto>(DeviceHubMethods.UpdateRequested, info => _updates.RequestUpdate(info));

        connection.On<RemoteSessionRequest>(DeviceHubMethods.RemoteSessionRequested, request => _remote.Start(request));
        connection.On<RemoteSessionStopRequest>(DeviceHubMethods.RemoteSessionStopped, request => _remote.Stop(request.SessionId));
        connection.On<ChildMessageDto>(DeviceHubMethods.MessageReceived, message =>
        {
            _summary.RequestRefresh();
            _ = _messages.HandleIncomingAsync(message, CancellationToken.None);
        });
        connection.On<ChildMessageDto>(DeviceHubMethods.MessageStatusChanged, message => _messages.ApplyStatusUpdate(message));
        connection.On<bool>(DeviceHubMethods.MetricsModeChanged, fast => _fastMetrics = fast);
        connection.On<DevicePowerCommandDto>(DeviceHubMethods.PowerCommand, command =>
            _power.Handle(command, result => ReportPowerResultAsync(connection, result)));
        connection.On<Guid>(DeviceHubMethods.PowerCancel, commandId => _power.Cancel(commandId));

        connection.On<DeviceStateDto>(DeviceHubMethods.DeviceStateChanged, state =>
        {
            Loc.SetLanguage(state.Language);
            _runtime.ApplyServerState(state);
            if (_overrides.HasPending && _overrides.LastPending is { } pending)
                _runtime.ApplyLocalOverride(pending.Option, pending.Minutes);
            _ = _categories.UpdateAsync(state.Categories, CancellationToken.None);
            MicrosoftBackgroundPolicy.Apply(state.ReduceMicrosoftBackground, _logger, "server state");
            _summary.RequestRefresh();
            _logger.LogInformation("Device state: manual={Manual} unlock={Unlock} bonus={Bonus} schedules={Schedules} sites={Sites} apps={Apps} categories={Categories}",
                state.ManualLock, state.UnlockUntilUtc, state.BonusUntilUtc, state.Schedules.Count,
                state.WebsiteRules.Count, state.AppRules.Count, state.Categories.Count);
        });

        connection.Reconnecting += error =>
        {
            _logger.LogWarning(error, "Hub connection lost; reconnecting");
            return Task.CompletedTask;
        };
        connection.Reconnected += connectionId =>
        {
            _logger.LogInformation("Hub reconnected as {ConnectionId}", connectionId);
            WritePresence(true);
            _summary.RequestRefresh();
            _ = _messages.PullAsync(CancellationToken.None);
            _ = _messages.FlushOutboxAsync(CancellationToken.None);
            return Task.CompletedTask;
        };
        connection.Closed += error =>
        {
            _logger.LogWarning(error, "Hub connection closed");
            WritePresence(false);
            return Task.CompletedTask;
        };

        try
        {
            await connection.StartAsync(stoppingToken).WaitAsync(TimeSpan.FromSeconds(60), stoppingToken);
            _lastLoopTickUtc = DateTime.UtcNow;
            _logger.LogInformation("Connected to hub as device {DeviceId}", credential.DeviceId);
            WritePresence(true);
            _summary.RequestRefresh();
            await _messages.PullAsync(stoppingToken).WaitAsync(StepTimeout, stoppingToken);
            await _messages.FlushOutboxAsync(stoppingToken).WaitAsync(StepTimeout, stoppingToken);
        }
        catch (Exception ex)
        {
            _logger.LogError(ex, "Hub connection failed");
            try { await connection.DisposeAsync().AsTask().WaitAsync(TimeSpan.FromSeconds(10)); } catch { }
            try { await TryRefreshAsync(stoppingToken).WaitAsync(StepTimeout, stoppingToken); }
            catch (TimeoutException) { _logger.LogWarning("Credential refresh timed out"); }
            throw;
        }

        var lastRefresh = DateTime.UtcNow;
        var lastHeartbeatOk = DateTime.UtcNow;
        using var timer = new PeriodicTimer(TimeSpan.FromSeconds(30));
        try
        {
            while (await timer.WaitForNextTickAsync(stoppingToken))
            {
                _lastLoopTickUtc = DateTime.UtcNow;
                if (connection.State == HubConnectionState.Connected)
                {
                    try
                    {
                        // Every step is time-boxed: after sleep/resume a call can hang on a half-open
                        // socket, and an unbounded await here used to freeze presence silently.
                        await connection.InvokeAsync("Heartbeat", DateTime.UtcNow, TimeZoneInfo.Local.Id, ClientVersion, stoppingToken)
                            .WaitAsync(StepTimeout, stoppingToken);
                        lastHeartbeatOk = DateTime.UtcNow;
                        WritePresence(true);
                        if (_overrides.HasPending)
                            await _overrides.SyncPendingAsync(_options, stoppingToken).WaitAsync(StepTimeout, stoppingToken);
                        if (_messages.HasPendingOutbox)
                            await _messages.FlushOutboxAsync(stoppingToken).WaitAsync(StepTimeout, stoppingToken);
                        await ReportMetricsAsync(connection, stoppingToken).WaitAsync(StepTimeout, stoppingToken);
                    }
                    catch (OperationCanceledException) when (stoppingToken.IsCancellationRequested)
                    {
                        throw;
                    }
                    catch (TimeoutException)
                    {
                        _logger.LogWarning("Heartbeat step timed out after {Seconds}s", (int)StepTimeout.TotalSeconds);
                    }
                    catch (Exception ex)
                    {
                        _logger.LogWarning(ex, "Heartbeat failed");
                    }
                }

                if (DateTime.UtcNow - lastRefresh > TimeSpan.FromDays(1))
                {
                    try { await TryRefreshAsync(stoppingToken).WaitAsync(StepTimeout, stoppingToken); }
                    catch (TimeoutException) { _logger.LogWarning("Credential refresh timed out"); }
                    lastRefresh = DateTime.UtcNow;
                }

                if (connection.State == HubConnectionState.Disconnected)
                {
                    _logger.LogWarning("Hub is disconnected; cycling connection");
                    break;
                }

                if (DateTime.UtcNow - lastHeartbeatOk > HeartbeatStaleAfter)
                {
                    _logger.LogWarning("No successful heartbeat for {Seconds}s (hub state {State}); cycling connection",
                        (int)(DateTime.UtcNow - lastHeartbeatOk).TotalSeconds, connection.State);
                    WritePresence(false);
                    break;
                }
            }
        }
        finally
        {
            try { await connection.StopAsync(CancellationToken.None).WaitAsync(TimeSpan.FromSeconds(10)); }
            catch (Exception ex) { _logger.LogWarning(ex, "Hub stop did not finish cleanly"); }
            try { await connection.DisposeAsync().AsTask().WaitAsync(TimeSpan.FromSeconds(10)); }
            catch (Exception ex) { _logger.LogWarning(ex, "Hub dispose did not finish cleanly"); }
        }
    }

    private static readonly TimeSpan StepTimeout = TimeSpan.FromSeconds(30);
    private static readonly TimeSpan HeartbeatStaleAfter = TimeSpan.FromMinutes(2);
    private static readonly TimeSpan LoopStallLimit = TimeSpan.FromMinutes(6);
    private DateTime _lastLoopTickUtc = DateTime.UtcNow;
    private Task? _metricsTask;

    /// <summary>
    /// Last-resort guard: if the client loop stops ticking entirely (a hang no timeout could reach),
    /// crash the process so the Windows service recovery settings restart it within seconds.
    /// </summary>
    private async Task WatchdogAsync(CancellationToken stoppingToken)
    {
        using var timer = new PeriodicTimer(TimeSpan.FromMinutes(1));
        var lastWatchdogTick = DateTime.UtcNow;
        try
        {
            while (await timer.WaitForNextTickAsync(stoppingToken))
            {
                var now = DateTime.UtcNow;
                var gap = now - lastWatchdogTick;
                lastWatchdogTick = now;
                if (gap > TimeSpan.FromMinutes(2))
                {
                    // The PC was asleep (or the clock jumped); give the loop a fresh window after resume.
                    _lastLoopTickUtc = now;
                    continue;
                }
                var stalled = DateTime.UtcNow - _lastLoopTickUtc;
                if (stalled > LoopStallLimit && !File.Exists(ClientPaths.UpdateInProgressFile) && !File.Exists(ClientPaths.UninstallingFile))
                {
                    _logger.LogCritical("Client loop has not ticked for {Minutes} minutes; restarting the service", (int)stalled.TotalMinutes);
                    WritePresence(false);
                    await Task.Delay(TimeSpan.FromSeconds(2), CancellationToken.None);
                    Environment.FailFast("OpControl Parental client loop stalled; service recovery will restart it.");
                }
            }
        }
        catch (OperationCanceledException) { }
    }

    public override async Task StopAsync(CancellationToken cancellationToken)
    {
        try
        {
            Directory.CreateDirectory(ClientPaths.PrivateDirectory);
            var update = File.Exists(ClientPaths.UpdateInProgressFile);
            var uninstall = File.Exists(ClientPaths.UninstallingFile);
            var recentUpdate = false;
            try
            {
                if (File.Exists(ClientPaths.UpdateCompletedFile))
                {
                    var completed = File.GetLastWriteTimeUtc(ClientPaths.UpdateCompletedFile);
                    recentUpdate = DateTime.UtcNow - completed < TimeSpan.FromMinutes(10);
                }
            }
            catch { }
            if (uninstall)
            {
                _browser.RemoveAll();
                MicrosoftBackgroundPolicy.Remove(_logger);
            }
            if (!update && !uninstall && !recentUpdate)
            {
                QueueTamper("service-stopped", "");
                _logger.LogWarning("Service stopped while not updating or uninstalling");
            }
            File.WriteAllText(ClientPaths.CleanShutdownFile, DateTime.UtcNow.ToString("o"));
        }
        catch { }
        await base.StopAsync(cancellationToken);
    }

    private static Task ReportPowerResultAsync(HubConnection connection, DevicePowerResultDto result) =>
        connection.State == HubConnectionState.Connected
            ? connection.InvokeAsync(DeviceHubMethods.ReportPowerResult, result)
            : Task.CompletedTask;

    private async Task ReportMetricsAsync(HubConnection connection, CancellationToken ct)
    {
        if (connection.State != HubConnectionState.Connected) return;
        var fast = _fastMetrics;
        var due = fast || DateTime.UtcNow - _lastMetricsSentUtc >= TimeSpan.FromMinutes(5);
        if (_metricsTask is { IsCompleted: false }) return; // a previous collect is still stuck; skip
        var collect = Task.Run(() => _metricsCollector.Collect(), ct);
        _metricsTask = collect;
        var metrics = await collect.WaitAsync(StepTimeout, ct);
        if (!due) return;
        await connection.InvokeAsync(DeviceHubMethods.ReportMetrics, metrics, ct);
        _lastMetricsSentUtc = DateTime.UtcNow;
    }

    private async Task TryRefreshAsync(CancellationToken ct)
    {
        if (_credential is null) return;
        var refreshed = await _enrollment.RefreshAsync(_options.ServerUrl, _credential.Credential, ct);
        if (refreshed is null) return;
        _credential.Credential = refreshed.Credential;
        _credential.ExpiresUtc = refreshed.CredentialExpiresUtc;
        _credential.UpdatedUtc = DateTime.UtcNow;
        _credentials.Save(_credential);
        _logger.LogInformation("Device credential refreshed; expires {Expires:u}", _credential.ExpiresUtc);
    }
}
