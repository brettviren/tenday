# Ten Day for Android

An app that shows the [web page](../docs) full screen, and home screen widgets that show the same forecasts. It needs Android 11 or later.

## Build and install

You need a JDK (17 or 21) and the Android SDK with platform 34.

    export ANDROID_HOME=~/Android/Sdk
    ./gradlew assembleRelease
    adb install -r app/build/outputs/apk/release/app-release.apk

Or copy the APK to the phone and open it there. It is signed with your own debug key (`~/.android/debug.keystore`). Android only installs an update over an app signed with the same key, so keep that file.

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

## Develop

    ./gradlew testDebugUnitTest lintDebug

The tests draw widgets into `app/build/pictures/`. After changing how widgets look, update the pictures in the widget picker:

    cp app/build/pictures/preview_*.png app/src/main/res/drawable-nodpi/

Weather data by [Open-Meteo](https://open-meteo.com), CC BY 4.0, free for non-commercial use.
