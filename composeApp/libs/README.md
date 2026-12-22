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
