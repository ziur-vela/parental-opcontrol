# Parental OpControl

[English](README.md) · [Español](README.es.md)

Self-hosted parental control for families: a web dashboard for parents, a Windows client and an Android app for the child's devices, and Luna, a study helper that parents can supervise. Everything is available in English and Spanish.

**Status: beta. The Android app is experimental.** Features may change before the stable release. Get the newest version from [Releases](https://github.com/ziur-vela/parental-opcontrol/releases/latest).

![Parent dashboard with the Android app beside it](assets/media/hero.webp)

- **Your data stays on your server.** You run it with Docker on your own machine.
- **One set of rules for every device.** Schedules, limits and blocked items follow the child, not the computer.
- **It keeps working offline.** Devices remember the last rules they received.
- **Built with AI tools** for planning, architecture and code, with every change reviewed and tested by a person. See [Credits](#credits).

## Contents

[For parents](#for-parents) · [For kids](#for-kids) · [Luna](#luna-the-study-helper) · [Supported devices](#supported-devices) · [Install](#install-on-your-own-server) · [Update](#updating) · [Development](#development) · [License](#license)

## For parents

Home shows each device, the time left today and the actions used most: lock, unlock, bonus time, a quick message and live view.

![Home](assets/screenshots/dashboard-home.webp)

| Permissions | Schedule and daily limit |
|---|---|
| [![Permissions](assets/screenshots/dashboard-permissions.webp)](assets/screenshots/dashboard-permissions.webp) | [![Schedule](assets/screenshots/dashboard-schedule.webp)](assets/screenshots/dashboard-schedule.webp) |
| Block or allow apps and websites in one click, set a time limit, or allow something for a while. New apps wait for your decision. | Bedtime, homework or dinner locks for the whole week, and a daily limit shared by all devices. |

| Activity | Location |
|---|---|
| [![Activity](assets/screenshots/dashboard-activity.webp)](assets/screenshots/dashboard-activity.webp) | [![Location](assets/screenshots/dashboard-location.webp)](assets/screenshots/dashboard-location.webp) |
| Screen time by day, week and month, most used apps and websites, and what was blocked. | Where an Android phone is, today's path, and alerts when it arrives at or leaves a saved place. |

| Messages | Devices |
|---|---|
| [![Messages](assets/screenshots/dashboard-messages.webp)](assets/screenshots/dashboard-messages.webp) | [![Devices](assets/screenshots/dashboard-devices.webp)](assets/screenshots/dashboard-devices.webp) |
| Short messages between parents and child, with delivered and read status. | Live status, processor, memory, storage and battery. A device removed by mistake can be restored for 30 days. |

**Also included**

- Live view of the screen or camera: started by a parent, 10 minutes at most, no audio and nothing recorded.
- Website categories that update by themselves, such as adult content, gambling and social media. Ads and trackers can be blocked on Android.
- Alerts for tampering, limits, new apps and offline devices, by email, on the dashboard and as browser notifications.
- Co-parents with their own login and permissions, and two-factor authentication.

### On your phone

The dashboard fits phone screens and can be added to the home screen. It comes in a dark and a [light theme](assets/screenshots/dashboard-home-light.webp).

![The parent dashboard on a phone](assets/screenshots/dashboard-phone.webp)

## For kids

Children can always see their own rules: how much time is left, what locks next and why. The Android widget adds a clock whose sky follows the time of day.

![Android widget, My OpControl and messages to parents](assets/screenshots/android-kid.webp)

When something is blocked or time runs out, the screen says so calmly and offers a way to ask. Calls and messages to parents still work while an Android phone is locked.

![Blocked app, bedtime, focus time and daily limit screens on Android](assets/screenshots/android-screens.webp)

| My OpControl on Windows | Moon gray theme |
|---|---|
| ![My OpControl on Windows](assets/screenshots/windows-kid-night.webp) | ![Moon gray theme](assets/screenshots/windows-kid-gray.webp) |

## Luna, the study helper

Luna answers school questions with short explanations and guiding questions. It is optional and off until a parent turns it on.

![Luna on Android](assets/screenshots/android-luna.webp)

- Bring your own AI key. Every question and answer passes a safety filter before the child sees it.
- Parents can read every chat, review flagged topics, set a daily message limit and pause Luna.
- Luna can search the web and shows where it found the answer.
- Schedules and locks apply to Luna too.

| Settings for each child | Review chats |
|---|---|
| [![Luna settings](assets/screenshots/dashboard-luna.webp)](assets/screenshots/dashboard-luna.webp) | [![Luna chat review](assets/screenshots/dashboard-luna-review.webp)](assets/screenshots/dashboard-luna-review.webp) |

| Sources for an answer | Searching the web |
|---|---|
| ![Sources](assets/screenshots/windows-luna-sources.webp) | ![Web search](assets/screenshots/windows-luna-search.webp) |

### Play with Luna

**Moon Tower** turns adding up to 10 or 20 into a building game against Luna. It is available on Windows. **Orbit** and **Crater Clash** are planned next.

| Moon Tower | Orbit (planned) | Crater Clash (planned) |
|---|---|---|
| ![Moon Tower](assets/screenshots/game-moon-tower.webp) | ![Orbit design](assets/screenshots/game-orbit.webp) | ![Crater Clash design](assets/screenshots/game-crater-clash.webp) |

## Video demo (5:45)

[<img src="assets/media/video-thumb.webp" alt="Watch the demo on YouTube" width="560">](https://youtu.be/khIcOS5drO8)

The video was recorded with an earlier version: it shows the previous dashboard design and does not include Android.

## Supported devices

| | Windows (beta) | Android (experimental beta) | Android TV (experimental, for experts) |
|---|---|---|---|
| Version | Windows PC, 64-bit | Android 8.0 or newer | Google TV or Android TV; not for the regular user |
| Screen time, schedules and locks | Yes | Yes | Yes |
| Block and limit apps | Yes | Yes | Yes |
| Website filter | Yes | Yes | Yes |
| Block ads and trackers | Not yet | Yes | Yes |
| Live view (parent-initiated) | Yes | Yes | Yes |
| Location and saved places | No | Yes | No |
| Luna | Yes, with games | Yes | No |
| Updates from your own server | Yes | Yes | Yes |

> [!WARNING]
> **The Android app is experimental.** It has only been tested on two phones, and other brands and Android versions may behave differently. Try the locks yourself before relying on them, and do not make it your only protection.

The Android app is installed from your own server, not from Google Play. No factory reset is needed. An installation without a reset is harder to remove but not impossible, so the app also alerts parents when someone tries.

### Android TV: experimental beta, for experts only

The Android TV app is an experimental beta for expert users. It needs a computer with adb to install and set up. A factory reset with the button on the box cannot be prevented. The TV has its own daily limit and its home screen can be edited from the dashboard. TV has no location, camera, messages or Luna.

## Install on your own server

You need a Linux machine with Docker Engine and the Docker Compose plugin, a domain name and HTTPS (a reverse proxy or tunnel in front of the web port).

1. Download `docker-compose.yml`, `.env.example` and `LICENSE` from the [latest release](https://github.com/ziur-vela/parental-opcontrol/releases/latest) into a folder such as `/opt/stacks/opcontrol-parental`.
2. Copy `.env.example` to `.env` and fill in:
   - `POSTGRES_PASSWORD`: a long random password.
   - `UPDATER_SECRET`: run `openssl rand -hex 32`.
   - `STACK_DIR`: the absolute path of this folder.
   - `PUBLIC_BASE_URL`: the address families will use, for example `https://parental.example.com`.
3. Start it with `docker compose up -d`.
4. Read the first-start setup token: `docker compose logs web | grep 'FIRST-RUN SETUP'`.
5. Open `https://your-address/setup`, enter the token and create the first server administrator. Email (SMTP) settings are optional.

The setup page disappears after the first administrator is created. Other families join by invitation from Server admin. The web container runs without the Docker socket; only the updater container has it.

### Add a child's device

1. In the dashboard, open **Family > Add device** and choose the child and the type of device.
2. On a computer, open the link and run the installer. On a phone, scan the QR code, install the app and tap **Connect this phone**.
3. On Android, follow the setup list in the app. Turn on **Always-on VPN**, but leave **Block connections without VPN** off, because it cuts the phone's internet.

If a phone uses Google Family Link, first allow **Apps from unknown sources** for it in the Family Link app.

## Updating

**Server:** Server admin > **Updates** checks GitHub for stable releases every six hours. **Update now** backs up the database, downloads the new image by digest, restarts the web container and returns to the previous version if the new one is not healthy within three minutes. The GitHub check can be turned off for offline installations.

**Devices:** Windows and Android devices update from your own server. Use **Update now** in Family > Devices, or let them check by themselves. Android may ask to confirm the installation.

## Development

| Project | Purpose |
|---|---|
| `src/OpControl.Parental.Server` | ASP.NET Core 10, Blazor Server dashboard, API, SignalR device hub, EF Core |
| `src/OpControl.Parental.Contracts` | Shared rules, data contracts and hub method names |
| `src/OpControl.Parental.Client.Windows` | Windows service: enrollment, credentials, rules and offline state |
| `src/OpControl.Parental.Client.Windows.Helper` | Lock window and My OpControl in the child's session |
| `src/OpControl.Parental.Luna` | Luna window and games on Windows |
| `src/OpControl.Parental.Setup` | Windows setup wizard |
| `src/OpControl.Parental.Localization` | English and Spanish texts for the Windows client and setup |
| `android` | Android app (Kotlin, Jetpack Compose) |
| `tests/OpControl.Parental.Tests` | Server, rules and client tests |

```bash
dotnet restore
dotnet build
dotnet test
```

The server targets .NET 10. Windows installer, Android and database migration steps are in [BUILDING.md](BUILDING.md). Contributions are welcome: see [CONTRIBUTING.md](CONTRIBUTING.md).

## Credits

Parental OpControl was designed, directed and tested by Ziur, and built with AI assistance: design, planning, code and code review with **Claude** by Anthropic, and code written with **OpenCode**, the open-source AI coding agent, using **DeepSeek V4.1 Flash** by DeepSeek. Every change was reviewed and tested by a person before release.

Created by Ziur · OpControl IT. Third-party components, fonts and data sources are listed in [THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md). The people and data in the pictures are fictional.

## License

Parental OpControl is free for personal and other non-commercial use under the [PolyForm Noncommercial License 1.0.0](LICENSE). You may use, change and share it for non-commercial purposes, and you must keep the Required Notice:

`Required Notice: Copyright (c) 2026 Ziur / OpControl IT Solutions (https://opcontrol.net)`

Commercial use (selling it, offering it as a paid service, or using it inside a business) needs written permission from OpControl IT Solutions. Contact `hendry.ruiz@opcontrol.net`.

The project may move to an open-source license (AGPL-3.0) if it gets contributors. By sending a contribution you agree that it may be distributed under this license and under any future license chosen by the copyright holder, including AGPL-3.0. See [CONTRIBUTING.md](CONTRIBUTING.md).
