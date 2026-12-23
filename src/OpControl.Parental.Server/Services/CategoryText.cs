// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

namespace OpControl.Parental.Server.Services;

public static class CategoryText
{
    public static string Name(string key, string fallback, string? language = null) => key switch
    {
        "ads" => AppText.Get("Category.Ads", language),
        "adult" => AppText.Get("Category.Adult", language),
        "gambling" => AppText.Get("Category.Gambling", language),
        "social" => AppText.Get("Category.Social", language),
        "fakenews" => AppText.Get("Category.FakeNews", language),
        "ai" => AppText.Get("Category.Ai", language),
        "bypass" => AppText.Get("Category.Bypass", language),
        _ => fallback
    };
}
