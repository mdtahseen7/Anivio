# Anivio katakana mark

アニ ("ani") built from straight strokes with rounded corners, white on #0C0D0F, with the lower bar of ニ as a red (#E8412C) play wedge. Splash (1.9 s): the kana are written in stroke order, the red wedge shoots out, the mark holds, then the splash fades.

Regenerate icons, the splash preview and `AnivioSplash.kt`:

    pip install cairosvg fonttools
    python3 design/anivio-branding/src/final_ani.py /tmp/anivio-out composeApp/src/commonMain/composeResources/font/jetbrains_sans_bold.ttf

Outputs land in `/tmp/anivio-out/drop-in/` in repo paths. Needs ffmpeg for the preview video.
