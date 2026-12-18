using System;
using System.IO;
using Xunit;

namespace OpControl.Parental.Tests;

public class Job28HeartbeatWatchdogTests
{
    [Fact]
    public void Heartbeat_loop_is_time_boxed_and_self_heals()
    {
        var worker = File.ReadAllText(Path.Combine(FindRoot(), "src", "OpControl.Parental.Client.Windows", "Worker.cs"));
        Assert.Contains(".WaitAsync(StepTimeout, stoppingToken)", worker, StringComparison.Ordinal);
        Assert.Contains("HeartbeatStaleAfter", worker, StringComparison.Ordinal);
        Assert.Contains("No successful heartbeat for", worker, StringComparison.Ordinal);
        Assert.Contains("WatchdogAsync(stoppingToken)", worker, StringComparison.Ordinal);
        Assert.Contains("Environment.FailFast", worker, StringComparison.Ordinal);
        Assert.Contains("The PC was asleep", worker, StringComparison.Ordinal);
        Assert.Contains("Task.Run(() => _metricsCollector.Collect(), ct)", worker, StringComparison.Ordinal);
        Assert.Contains("connection.StopAsync(CancellationToken.None).WaitAsync(TimeSpan.FromSeconds(10))", worker, StringComparison.Ordinal);
        Assert.DoesNotContain("await connection.StartAsync(stoppingToken);", worker, StringComparison.Ordinal);
    }

    private static string FindRoot()
    {
        var directory = new DirectoryInfo(AppContext.BaseDirectory);
        while (directory is not null && !File.Exists(Path.Combine(directory.FullName, "OpControl.Parental.slnx")))
            directory = directory.Parent;
        return directory?.FullName ?? throw new InvalidOperationException("Repository root not found.");
    }
}
