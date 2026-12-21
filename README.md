<div align="center">

  <img src="design/anivio-branding/anivio-icon-full.svg" alt="Anivio app icon" width="112" />

  <h1>Anivio</h1>

  <p>
    A free, open-source <strong>anime player for Android and Windows</strong>, with a manga reader on Android.
  </p>

  [Website](https://anivio.eu.cc/) · [Downloads](https://anivio.eu.cc/#download) · [Releases](https://github.com/mdtahseen7/Anivio/releases) · [Providers](https://github.com/mdtahseen7/Anivio-providers)

</div>

## Get Anivio

| Platform | Download |
| --- | --- |
| Android | Get the APK from [GitHub Releases](https://github.com/mdtahseen7/Anivio/releases). Release builds are for `arm64-v8a` devices. |
| Windows x64 | Get the EXE installer from [Anivio Downloads](https://anivio.eu.cc/#download). |
| Web | Sign in to your [Anivio dashboard](https://anivio.eu.cc/account). |

The app checks GitHub Releases for updates, so each published release reaches existing installs on its own.

<img src="website/public/showcase/windows-home.webp" alt="Anivio for Windows showing the Home screen and Continue Watching" width="960" />

## Features

- **Discover:** trending and seasonal titles from AniList, Discover filters, an airing schedule, and pages for episodes, trailers, reviews, and related titles.
- **Watch:** sub or dub streams from provider plugins and Stremio-style addons, debrid services (Real-Debrid, Premiumize, TorBox), torrent (P2P) streams, and offline downloads.
- **Player:** subtitle styling, intro and outro skipping, and optional Anime4K enhancement on supported playback engines.
- **Keep track:** sync your lists with AniList and MyAnimeList, get notified when a saved show airs a new episode, and see your watch stats.
- **Together:** Watch Party with synchronized playback and chat, and optional Discord Rich Presence.
- **Profiles:** separate libraries and watch progress for each profile, with anime avatars, banners, and themes.
- **Manga (Android):** a reader with saved chapter progress and configurable reading directions.

The web dashboard brings Continue Watching, profiles, saved titles, sources, and synced app preferences into one place. [Explore the website](https://anivio.eu.cc/#features)

## Providers

Streams come from JavaScript provider plugins that run inside the app. Anivio offers its official repositories during setup and in **Settings → Content & Discovery → Plugins**:

- [Anivio-providers](https://github.com/mdtahseen7/Anivio-providers): anime stream providers.
- [Anivio-Manga-Providers](https://github.com/mdtahseen7/Anivio-Manga-Providers): manga sources.

To write your own provider, see the [plugin guide](plugins/PLUGIN_GUIDE.md).

## Branches

- [`main`](https://github.com/mdtahseen7/Anivio/tree/main) is the default branch for Android and the website.
- [`windows`](https://github.com/mdtahseen7/Anivio/tree/windows) is the Windows source branch.

## Releases

Run the [**Anivio release**](https://github.com/mdtahseen7/Anivio/actions/workflows/build-apk.yml) workflow from `main`. It publishes the release by default. Choose **Draft** to review the packages first, or **Artifact** to keep test builds in Actions only. Turn on **Build Windows x64 and attach it to the same release** to ship the Android APK and the Windows EXE under one version. The [release guide](scripts/ANDROID_RELEASES.md) covers versioning and the beta channel.

## Build from source

```bash
git clone https://github.com/mdtahseen7/Anivio.git
cd Anivio
```

The shared app is built with Kotlin Multiplatform and Compose Multiplatform.

### Android

Requires Android Studio, the Android SDK, and JDK 21 (the version CI uses).

```bash
./gradlew :androidApp:assembleFullDebug
```

`full` is the sideload build with every feature. `playstore` is a reduced flavor for store builds.

### Windows

Windows packages are built from the `windows` branch with the native libmpv player, the WebView2 SDK, and an Inno Setup installer. [Windows packaging workflow](.github/workflows/windows-package.yml)

### Website

```bash
cd website
npm ci
npm run dev
```

See the [website setup guide](website/README.md) for the Supabase configuration, tests, and production build.

### iOS

iOS builds are not released, but the project still builds for the simulator. Requires macOS and Xcode.

```bash
env NUVIO_IOS_DISTRIBUTION=full xcodebuild \
  -project iosApp/iosApp.xcodeproj \
  -scheme iosApp \
  -configuration Debug \
  -sdk iphonesimulator \
  -derivedDataPath build/ios-derived-full-simulator \
  CODE_SIGNING_ALLOWED=NO \
  build
```

## Credits

Anivio is maintained by [Stella](https://github.com/mdtahseen7). It started as a fork of [Nuvio](https://nuvio.tv), and much of its player, addon, and sync code comes from that project, so thanks to the Nuvio contributors. Video enhancement includes work from the [Anime4K project](https://github.com/bloc97/Anime4K).

Anivio is not affiliated with Nuvio, AniList, MyAnimeList, or Discord. It hosts no video; streams come from the providers and addons you choose.

## License

Anivio is licensed under the [GNU General Public License v3.0](./LICENSE), carried over from Nuvio. You can use, change, and share it under those terms, and any version you distribute must also be released under GPL-3.0 with its source code.
