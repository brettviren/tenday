# Ten Day

Static files, no build step and no server code. Any HTTPS host works. HTTPS is required for installing and offline use.

Tailnet only (the phone must be on Tailscale):

    tailscale serve --bg /path/to/tenday

Then open the printed `https://<host>.<tailnet>.ts.net` address on the phone.

- Android Chrome: menu, Add to Home screen, Install
- iPhone Safari: Share, Add to Home Screen

Try it on a desktop: `python3 -m http.server -d tenday 8000`, then http://localhost:8000

Places, units, theme and the last forecast for each place are stored on the device only.
After editing files, bump `CACHE` in `sw.js`, or just open the app twice.

Data: https://open-meteo.com (CC BY 4.0, free for non-commercial use).
