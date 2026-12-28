# Ten Day

Ten days of weather on one screen: a strip of days above hourly graphs. It comes in three versions, all using forecasts from [Open-Meteo](https://open-meteo.com).

- [Web page](#web-page), at https://brettviren.github.io/tenday/
- [Android app and widgets](#android)
- [Terminal command](#terminal)

## Web page

![The forecast for Paris in a browser](screenshots/browser.png)

Open https://brettviren.github.io/tenday/ and choose a place. It can be installed as an app:

- Android Chrome: menu, Add to Home screen, Install
- iPhone Safari: Share, Add to Home Screen

Places, units, theme and the last forecast for each place are stored on the device only.

### Host it yourself

The page is the static files in [docs](docs), with no build step and no server code. Any HTTPS host works. HTTPS is required for installing and offline use.

Tailnet only (the phone must be on Tailscale):

    tailscale serve --bg /path/to/tenday/docs

Then open the printed `https://<host>.<tailnet>.ts.net` address on the phone.

Try it on a desktop: `python3 -m http.server -d docs 8000`, then http://localhost:8000

After editing files, bump `CACHE` in `sw.js`, or just open the app twice.

## Android

<img src="screenshots/android-app.png" width="32%" alt="The app showing the forecast for Paris"> <img src="screenshots/android-widgets-1.png" width="32%" alt="Five widgets of different sizes, colours and places"> <img src="screenshots/android-widgets-2.png" width="32%" alt="The largest widget, with ten days and all five graphs, above a five-day one">

The app shows the same page full screen. Its eight widgets go from a two-day square to ten days with all five graphs, for one place or wherever the phone is, on a transparent or coloured background, with the time if you like.

Download the APK from [Releases](https://github.com/brettviren/tenday/releases) and open it on a phone with Android 11 or later. See [android](android) for the widgets' settings and how to build it.

## Terminal

![The forecast for Paris in a kitty terminal](screenshots/terminal.png)

    uv tool install /path/to/tenday/tenday
    tenday show Paris -g 2

It draws in a [kitty](https://sw.kovidgoyal.net/kitty/) terminal, or writes a PNG or SVG file from any terminal. See [tenday](tenday) for its options.

## Data

Weather data by [Open-Meteo](https://open-meteo.com), CC BY 4.0, free for non-commercial use.
