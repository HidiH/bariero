# Bariero

**Blocks ads and trackers on your whole Android device, on the device itself, without root.**

Bariero answers the DNS requests of your apps. Addresses on a blocklist lead nowhere, everything
else goes to the DNS server of your choice. Only DNS passes through Bariero's local VPN; all other
traffic takes its usual way and never touches a foreign server.

Some apps that often have trouble with a VPN are not filtered by default, among them the Play Store,
Gmail, Google Photos, Signal and Threema. You can change that for each app under *Apps*.

No account, no ads, no analytics. English and German.

<p>
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" width="200" alt="Home screen">
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" width="200" alt="Activity">
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" width="200" alt="Details of an address">
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4.png" width="200" alt="Blocklists">
</p>

[Deutsche Beschreibung](README.de.md)

## Features

- Watch requests live and block or allow any address with one tap
- See which list blocks an address and which app asked for it
- About 40 blocklists straight from their authors, with a measured default selection, plus any list from a web address
- Pause for 5 minutes up to 4 hours without disconnecting
- Exclude single apps, or filter only selected apps
- 20 DNS servers from 14 providers, encrypted (DNS over HTTPS) or plain, or your own server
- Names in your home network such as `fritz.box` are still answered by your router
- If a network blocks your DNS server, use the one from the network with one tap, only while you are there
- Back up rules, lists and settings to a file and restore them
- Checks whether Android or the device maker could stop the filter in the background and leads to the right setting
- Finds own rules that no longer change anything
- Quick settings tile, app shortcuts, control by Tasker and similar apps
- Built to save power: it rests while the screen is off

## Install

Download the APK from [Releases](../../releases). It updates over any earlier release.

Verify that it comes from this project before you install it. The SHA-256 fingerprint of the signing certificate is

```
A6:D2:6F:CF:0C:88:13:F8:FF:EB:FD:64:2B:3D:B8:08:8C:5A:93:57:50:B7:46:21:EB:8B:9C:8A:4B:5F:C8:3C
```

for example with `apksigner verify --print-certs bariero-*.apk` or the app AppVerifier.

Google Play does not allow apps that block ads in other apps, so Bariero is not available there.

## Default blocklists

HaGeZi Pro, HaGeZi Threat Intelligence and the AdGuard DNS filter. In a test on 16 December 2026 against
3,570 live ad addresses that at least three unrelated lists agree on, this selection blocked 96 %
(OISD Small alone: 46 %), and of 97 commonly needed addresses such as banks, payment and
messaging services it blocked only Google Analytics and the German audience measurement IVW.

The lists belong to their authors and are downloaded from them directly; Bariero does not ship them.

## Permissions

| Permission | Why |
|---|---|
| VPN | Receive the DNS requests of other apps. Only DNS goes through it |
| Internet, network state | Forward requests, download lists, notice network changes |
| Notifications, foreground service | Show that the filter is running, so Android keeps it alive |
| Start at boot | Turn the filter back on after a restart or an update |
| See installed apps | Let you exclude or select apps |
| Ignore battery optimizations | Ask once to be exempt, see [Keep the filter running](#keep-the-filter-running) |

## Keep the filter running

Some device makers stop apps in the background. Bariero checks the settings it can and shows what is
missing under *Settings → Keep the filter running*. More tips for your device:
[dontkillmyapp.com](https://dontkillmyapp.com).

## Privacy

See [PRIVACY.md](PRIVACY.md). In short: Bariero only talks to the DNS server you chose, to the
authors of your blocklists and to the DNS server of your network: for local names, to find the
blocklists, or when you ask for it. Statistics and rules stay on the device.

## Build

```sh
export JAVA_HOME=<JDK 17>
./gradlew :app:testDebugUnitTest     # tests of the filter core
./gradlew :app:assembleRelease       # app/build/outputs/apk/release/
```

Without a `keystore.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`) the release
APK is unsigned. Tests against real lists: `LISTEN=/path/a.txt,/path/b.txt ./gradlew :app:testDebugUnitTest -i`.

| Folder | Contents |
|---|---|
| `core/` | Rules, list formats, DNS, packets, statistics, backup. No Android, fully tested |
| `data/` | Storage, downloading and compiling lists, catalogue of lists and DNS providers |
| `vpn/` | Tunnel, forwarding, notification, start after reboot, tile |
| `ui/` | Jetpack Compose |

Source comments are in German.

### Keep your own lists out of git

`tools/git-hooks` stops every commit and push that would contain an entry from your own lists, a key,
a backup or an APK. It compares against `gesperrt.txt` and `erlaubt.txt` in a folder outside the repo:

```sh
git config core.hooksPath tools/git-hooks
git config bariero.privat /path/to/folder
```

## Control by other apps

Allow it under *Settings*, then send a broadcast to the package `de.hidi.bariero`:
`de.hidi.bariero.ON`, `.OFF`, `.RESUME` or `.PAUSE` (extra `minutes`, an integer, default 5).

## Written with AI

Most of Bariero's code, tests and texts were written by an AI, Claude Code by Anthropic. A human
decided what to build and how the app should behave, and uses it on their own devices. Automated tests
cover the filter core. There has been no independent code review or security audit. If you find a
mistake, please [report it](https://github.com/HidiH/bariero/issues).

## Contributing

Bug reports and ideas are welcome in English or German, see [CONTRIBUTING.md](CONTRIBUTING.md).

## License

[Mozilla Public License 2.0](LICENSE). Bariero is an independent fork of
[Blokada 5](https://github.com/blokadaorg/five-android), Copyright © 2021, 2022 Blocka AB, and is not
affiliated with Blocka AB. “Blokada” is a trademark of Blocka AB. See [NOTICE.md](NOTICE.md) for
third-party parts.
