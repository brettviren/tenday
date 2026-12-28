# Ten Day for Android

An app that shows the [web page](../docs) full screen, and home screen widgets that show the same forecasts. It needs Android 11 or later.

## Install

Download the APK from [Releases](https://github.com/brettviren/tenday/releases) and open it on the phone, or run `adb install -r` with it.

Android only installs an update over an app signed with the same key. To go from a build signed with another key to a release, uninstall the app first. That also removes its widgets and saved places.

## Build

You need a JDK (17 or 21) and the Android SDK with platform 34. For your own phone:

    export ANDROID_HOME=~/Android/Sdk
    ./gradlew installDebug

The page is copied from `docs/` when building. To change the app, change the page and build again.

## Widgets

Long-press the home screen, choose Widgets, then Ten Day.

| Widget               | Days | Icons | Graphs | Size in cells |
|----------------------|------|-------|--------|---------------|
| 2 days               | 2    | yes   | 0      | 2 × 2         |
| 5 day strip          | 5    | no    | 0      | 4 × 1         |
| 5 days               | 5    | yes   | 0      | 4 × 2         |
| Today                | 1    | no    | 1      | 4 × 2         |
| 5 days and a graph   | 5    | yes   | 1      | 4 × 3         |
| 3 days and 3 graphs  | 3    | no    | 3      | 4 × 4         |
| 10 days and 2 graphs | 10   | yes   | 2      | 4 × 4         |
| 10 days and all graphs | 10 | yes   | 5      | 4 × 6         |

A launcher with fewer rows makes the tall ones fit. These are starting points. Any widget can be resized, and its settings open when it is placed and again from its long-press menu:

- **Location**: one place, or wherever the phone is.
- **Contents**: 1 to 10 days, 0 to 5 graphs, icons, the place's name, the time as HH:MM, and units.
- **Look**: a transparent background or a colour, and light or dark text.

Forecasts are fetched about once an hour. If that fails, the widget shows the last one and says how old it is.

To follow the phone, a widget needs location allowed "all the time". Without that it uses the place where you last opened the app. Only an approximate location is asked for. It is rounded to about a kilometre before it goes to Open-Meteo, and Android's own geocoder is asked for the place's name.

## Release

Releases are signed with a key kept in [pass](https://www.passwordstore.org), under `tenday/android`. Make it once:

    ./release new-key

**Back up the password store and its GPG key.** If the signing key is lost, nobody can update the app without uninstalling it first.

For each release, set `versionName` and raise `versionCode` in `app/build.gradle.kts`, set the same version in `../tenday/pyproject.toml`, commit, and tag it with the version. Then:

    ./release
    git push origin master 1.0
    gh release create 1.0 app/build/tenday-1.0.apk --verify-tag --title "Ten Day 1.0" --notes-from-tag

`./gradlew assembleRelease` by itself makes an unsigned APK, which can't be installed.

## Develop

    ./gradlew testDebugUnitTest lintDebug

The tests draw widgets into `app/build/pictures/`. After changing how widgets look, update the pictures in the widget picker:

    cp app/build/pictures/preview_*.png app/src/main/res/drawable-nodpi/

Weather data by [Open-Meteo](https://open-meteo.com), CC BY 4.0, free for non-commercial use.
