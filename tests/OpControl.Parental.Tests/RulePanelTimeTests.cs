// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

using Microsoft.EntityFrameworkCore;
using OpControl.Parental.Contracts;
using OpControl.Parental.Server.Data;
using OpControl.Parental.Server.Services;
using Xunit;

namespace OpControl.Parental.Tests;

public sealed class RulePanelTimeTests
{
    [Fact]
    public async Task Timed_access_can_be_replaced_with_a_shorter_time_and_ended_early()
    {
        await using var db = new ParentalDbContext(new DbContextOptionsBuilder<ParentalDbContext>()
            .UseInMemoryDatabase(Guid.NewGuid().ToString()).Options);
        var family = new Family { Name = "Family" };
        var child = new Child { FamilyId = family.Id, Name = "Child" };
        db.Families.Add(family);
        db.Children.Add(child);
        await db.SaveChangesAsync();
        var rules = new RuleService(db, null!);
        await rules.UpsertWebsiteRuleAsync(family.Id, child.Id, null, "youtube.com", true, RuleMode.Always, null);

        await rules.AddItemBonusAsync(family.Id, child.Id, null, "site", "youtube.com", 120);
        await rules.EndItemBonusAsync(family.Id, child.Id, "site", "www.youtube.com");
        await rules.AddItemBonusAsync(family.Id, child.Id, null, "site", "youtube.com", 15, record: false);
        var bonus = Assert.Single((await rules.GetDevicePolicyAsync(family.Id, child.Id)).Bonuses);
        Assert.InRange(bonus.UntilUtc, DateTime.UtcNow.AddMinutes(13), DateTime.UtcNow.AddMinutes(16));
        Assert.Equal(1, await db.OverrideEvents.CountAsync());

        await rules.EndItemBonusAsync(family.Id, child.Id, "site", "youtube.com");
        var policy = await rules.GetDevicePolicyAsync(family.Id, child.Id);
        Assert.Empty(policy.Bonuses);
        Assert.True(Assert.Single(policy.Sites).IsBlocked);
    }
}
