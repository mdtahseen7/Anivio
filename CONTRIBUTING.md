# Contributing to Anivio

Thanks for helping improve Anivio.

## Pull requests

- Keep each pull request to one change, and say what it changes and why.
- Say how you tested it: the device or emulator, the build command and the flows you tried.
- For UI changes, add before and after screenshots or a short video.
- Talk to the maintainer before large changes, new dependencies or changes to how the app works, so your time isn't wasted.
- Don't commit secrets, `local.properties`, keystores, logs or build output.

Build steps are in the [README](README.md#build-from-source). Stream providers live in [Anivio-providers](https://github.com/mdtahseen7/Anivio-providers); see the [plugin guide](plugins/PLUGIN_GUIDE.md) to write one.

## Bug reports

Include the app version, platform and device, what you did, what you expected and what happened. Logs help a lot, especially for crashes:

```sh
adb logcat -d | tail -n 300
```

## License

By contributing, you agree that your contribution is licensed under the [GNU General Public License v3.0](LICENSE), like the rest of Anivio.
