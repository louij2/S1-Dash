# Building it

[Back to the README](../README.md) · [Design notes](DESIGN.md)

```sh
./gradlew assembleDebug     # app/build/outputs/apk/debug/app-debug.apk
```

You need JDK 17 and the Android SDK (API 34).

- **In a browser:** the UI is plain HTML/JS in `app/src/main/assets/ui/` and also runs in a desktop browser with demo
  data. Open `index.html?screen=perf&theme=s1`.
- **CI** runs the tests and builds a debug APK on every pull request and every push to `main`.
- **Releases** are signed and published with `scripts/release.sh`, which takes the next patch version. The release key
  is not in the repo, so builds you make yourself won't install over an official release (uninstall it first).
- **Screenshots** in the docs are rendered from the app's own UI by `docs/screens/render.sh`. A merge that changes the
  UI updates them.
- **Logo:** `docs/logo.svg` is the badge the app draws itself (`s1Badge()` in `app.js`).

Design notes: [DESIGN.md](DESIGN.md). Original mockup: [mockup/](mockup/).
