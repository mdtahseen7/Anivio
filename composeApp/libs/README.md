# Prebuilt Android libraries

Where the prebuilt libraries in this folder come from. Update this file whenever one changes, and
check the copies with `sha256sum -c SHA256SUMS`.

## nuvio-libass-0.0.18.aar

Draws ASS/SSA subtitles with libass in the ExoPlayer engine.

- Source: https://github.com/NuvioMedia/nuvio-libass, tag `v0.0.18`
  (commit `c1b27820bd5eed4d33a4b99d54046f29287973fa`).
- Same file as NuvioMobile ships. A build from that source matches it apart from the build ID in the
  native libraries.
- License: GPL-3.0. Its `ATTRIBUTION.md` derives it from [Plezy](https://github.com/edde746/plezy)
  (GPL-3.0) and [libass-android](https://github.com/peerless2012/libass-android) (Apache-2.0).
- Native libraries: `libasskt.so` for arm64-v8a, armeabi-v7a, x86 and x86_64, with libass statically
  linked from https://github.com/Laskco/mpvNova-libass, commit
  `6dc26f5d55be50c23ad2fac714b3cff865a1e922`.

| Statically linked | Version | License |
| --- | --- | --- |
| libass | 0.17.5 (fork) | ISC |
| FreeType | 2.14.3 | FreeType License |
| FriBidi | 1.0.16 | LGPL-2.1-or-later |
| HarfBuzz | 13.0.1 | MIT (Old MIT) |
| Fontconfig | 2.18.3 | MIT-style |
| Expat | 2.8.4 | MIT |
| libunibreak | 6.1 | zlib |

`libasskt.so` loads `libc++_shared.so` from the app, which other libraries already bring in.

It reads private fields of Media3's `MatroskaExtractor` (`extractorOutput`, `subtitleSample`), so it
has to be checked again whenever Media3 is upgraded.

## Patched Media3 1.8.0

`lib-common`, `lib-datasource`, `lib-datasource-okhttp`, `lib-exoplayer`, `lib-exoplayer-hls` and
`lib-extractor` replace the Media3 modules of the same name, which `composeApp/build.gradle.kts`
excludes. The other Media3 modules are the stock 1.8.0 ones. Keep the six together and on 1.8.0: they
share changed classes.

- Source: https://github.com/halibiram/media, branch `nuvio-mobile-exo-engine`, commit `23ca555cd9`,
  a fork of [androidx/media](https://github.com/androidx/media) 1.8.0.
- Same files as NuvioMobile ships. In a build from that source every class file is identical, and so is
  the code of the native libraries.
- License: Apache-2.0, like Media3.
- Changes to Media3, all by the fork's authors:
  - Matroska: zlib-compressed samples, tracks and cues placed after the video, cut-off or zero-padded
    files, DTS-HD, DTS:X and HLG detection, stale Dolby Vision records.
  - MPEG-TS: Blu-ray M2TS files, TrueHD and PGS tracks.
  - MP4: files with the index at the end no longer seek for every subtitle; empty `tx3g` samples are
    skipped.
  - ExoPlayer: Dolby Vision profile 7 as HEVC, and optional playback buffers in native memory
    (`NuvioEngineConfig`), off unless the app turns them on.

To check them, run `./gradlew :lib-common:assembleRelease` (and the same for the other five) in the fork
and compare the classes inside the AARs.
