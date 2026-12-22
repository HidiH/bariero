# Notice

Bariero is licensed under the Mozilla Public License 2.0, see [LICENSE](LICENSE).

## Blokada 5

Bariero started as a fork of [Blokada 5](https://github.com/blokadaorg/five-android)
(commit 99b5722), Copyright © 2021, 2022 Blocka AB, written by Karol Gusak and others, licensed under the
MPL 2.0. The user interface, the tunnel and the filter core have since been
rewritten. The list of apps that are not filtered by default (`data/Apps.kt`) is taken from Blokada 5. Bariero is not
affiliated with Blocka AB. “Blokada” is a trademark of Blocka AB.

## Libraries

| Component | License |
|---|---|
| AndroidX, Jetpack Compose, Material 3 | Apache 2.0 |
| Kotlin, kotlinx.coroutines, kotlinx.serialization | Apache 2.0 |
| OkHttp, Okio | Apache 2.0 |
| Public Suffix List (bundled with OkHttp) | MPL 2.0 |
| Material Icons | Apache 2.0 |

The full license texts are in [`app/src/main/res/raw`](app/src/main/res/raw) and in the app under
*Settings → About Bariero*.

## Device settings

The names of the settings pages of device makers in `data/Reliability.kt` follow
[AutoStarter](https://github.com/judemanutd/AutoStarter) ([MIT](app/src/main/res/raw/license_autostarter.txt), Copyright © 2018 Jude Fernandes) and
[i2pd-android](https://github.com/PurpleI2P/i2pd-android) ([BSD 3-Clause](app/src/main/res/raw/license_i2pd.txt),
Copyright © 2013-2021 The PurpleI2P Project). Guides for
devices are linked, not included, from [dontkillmyapp.com](https://dontkillmyapp.com) (CC BY 4.0,
Urbandroid Team).

## Blocklists

Bariero does not ship blocklists. It downloads them from their authors, listed in
`data/Catalog.kt` and in the app; each list has its own license.
