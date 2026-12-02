# Desk Clock

A full-screen bedside/desk clock for an Android phone. It shows the time and date on one side, and on the other side room and outside readings plus the phone's battery.

```
 2:05 PM                 ROOM     OUTSIDE
                         22°      22°          ← temperature
 WEDNESDAY · 2 DEC       73%      48%          ← humidity
                         35       131          ← PM2.5 (µg/m³)
                         Excellent Moderate
                         ▮▮▮▮▯ 87%  BATTERY
```

It comes in two forms built from the same page (`index.html`):

| Form | Where | Notes |
|---|---|---|
| **Android app** (main) | `DeskClock.apk` from the [`apk` release](https://github.com/barjeshjain-coder/desk-clock/releases/download/apk/DeskClock.apk) | Keeps the screen on by itself, reads the Mi air purifier and the battery |
| Web app (PWA) | https://barjeshjain-coder.github.io/desk-clock/ | Clock + outside weather only (a web page cannot talk to the purifier) |

## What it shows

- **Clock**: big time with seconds and AM/PM, plus the weekday and date. The layout scales itself to fill any screen, in landscape or portrait.
- **Room** column: temperature, humidity and PM2.5 from a **Xiaomi/Mi air purifier** on the same Wi‑Fi. It updates every minute. See [docs/purifier.md](docs/purifier.md).
- **Outside** column: temperature and humidity (updated every 10 min) and PM2.5 (every 20 min) for the chosen city, from the free [Open‑Meteo](https://open-meteo.com) APIs. No API key is needed.
- Both PM2.5 values use the **same rating scale** (the Mi app's bands), so the words match the numbers:

  | PM2.5 µg/m³ | Rating |
  |---|---|
  | 0–35 | Excellent |
  | 36–75 | Good |
  | 76–115 | Light pollution |
  | 116–150 | Moderate |
  | 151–250 | Heavy |
  | 250+ | Severe |

  The purifier's "AQI" is really PM2.5 in µg/m³. The US AQI is a different scale (PM2.5 158 ≈ US AQI 293), so it is not shown.
- **Battery**: the phone's charge %, with "Battery", "Charging" or "Charged". In the Colour theme the fill is green, amber under 30% and red under 15%, and ⚡ shows while charging. It updates every 30 s.
- **Footer**: when each side last updated (e.g. `Room 2:05 pm · Gurugram 2:05 pm`), or an error like `Purifier offline`. Bottom right is **Settings**.

## Settings

| Setting | Options | Default |
|---|---|---|
| Location | type a city, or *Use my location* | none (Outside shows `--` until set) |
| Theme | Mono · Colour · Amber (warm, for night) | Mono |
| Clock | 12 h · 24 h | 12 h |
| Seconds | Show · Hide | Show |
| Temperature | °C · °F | °C |
| Text | Light · Medium · Bold | Bold |
| Outdoor weather | Show · Hide (hide = Room column only) | Show |
| Dim 10 pm – 6 am | On · Off | On |
| Room purifier (Mi) | IP address + token, **Connect** / **Remove** | none |

**Done** always stays visible at the bottom of Settings. The phone's **Back** button closes Settings. Otherwise Back sends the app to the background, and it keeps running.

Settings are saved on the phone in `localStorage` (key `deskclock.v1`), so they survive app updates.

## Install / update on the phone

1. Open the [APK link](https://github.com/barjeshjain-coder/desk-clock/releases/download/apk/DeskClock.apk) on the phone (or scan a QR code of it), download it, and open it to install. Choose **Update** if it's already installed.
2. To connect the purifier, scan the setup QR code (see [docs/purifier.md](docs/purifier.md#connecting-the-app)), or type the IP and token in Settings.

Every push to `main` builds a new signed APK and replaces the file on the same link. Your settings are kept.

## How it is built

```
index.html            the whole app: layout, styles, clock, data loading (no framework)
fonts/InterTight.woff2  bundled font (SIL Open Font License), weights 100–900
sw.js                 service worker for the web version (offline shell; bump CACHE on each release)
manifest.webmanifest  PWA manifest
icons/                app icons
silent.webm/.mp4      tiny silent video: keeps the web version awake/unfrozen in Chrome
android/              native Android wrapper (plain Java, WebView)
  app/src/main/java/io/github/barjeshjaincoder/deskclock/
    MainActivity.java   full-screen WebView, keep-screen-on, JS bridge, setup link, Back handling
    MiIO.java           Xiaomi miIO protocol client (UDP 54321) for the purifier
.github/workflows/android.yml   CI: copies the page + font into the APK, builds and signs, publishes to the `apk` release
```

### Android wrapper

- Loads the bundled page from `https://appassets.androidplatform.net/assets/index.html` (via `WebViewAssetLoader`, so it is a secure origin).
- Adds `DeskClockApp` to the user agent. The page then skips the browser-only tricks (wake lock, silent video, full-screen tap, service worker).
- `FLAG_KEEP_SCREEN_ON`, hidden system bars, cut-out mode.
- JavaScript bridge `window.DeskClockNative`:
  - `miio(ip, token, method, paramsJson, reqId)` sends one miIO command on a background thread. The reply comes back as `window.__miio(reqId, replyJson, errorText)`.
  - `battery()` returns `{"level":0-100,"charging":bool}` from Android's battery broadcast.
- Deep link `deskclock://setup?purip=<ip>&purtoken=<32 hex>` opens the app and saves the purifier settings (used by the setup QR code).
- Back: `window.__back()` closes Settings if it's open, otherwise `moveTaskToBack`.

### Building

There is no local Android toolchain on the Mac. **Push to `main`, and GitHub Actions builds it** (JDK 17, Gradle 8.7, AGP 8.5, `compileSdk`/`targetSdk` 34, `minSdk` 24). `versionCode` = the workflow run number.

The signing key is **not** in the repo. CI reads it from the repo secrets `KEYSTORE_B64` and `KEYSTORE_PASSWORD`. The same key must be used for every build, otherwise the phone refuses the update.

To check page changes without a phone: open `index.html` in headless Chrome with a user agent containing `DeskClockApp`, and inject a stub `window.DeskClockNative` (fake `miio` and `battery`) before the main script. Take screenshots at 2400×1080 and 1080×2400.

### Code conventions

- Old-browser safe JS/CSS: no `??`, CSS `min()/max()/inset`, flex `gap` on the main layout, or object spread.
- All font weights are `calc(base + var(--wb))`, and the Text setting sets `--wb` (0 / 150 / 300).
- `fit()` measures the clock and the info panel at a known size and scales each to fill its area. It runs every minute and after each data load.
- The layout shifts a few pixels every minute to avoid OLED burn-in, and the page records freezes (Settings → Freeze log).

## Change log

| Date | Change |
|---|---|
| 2026-11-27 | First version: black-and-white clock + weather + US AQI web app (PWA) |
| 2026-11-28 | Auto-fit to any screen, bigger clock, keep-screen-on fixes, Mono/Colour/Amber themes, native Android app + CI |
| 2026-12-02 | Bundled Inter Tight font and bolder text (Text setting) |
| 2026-12-02 | Mi air purifier readings over local Wi‑Fi (miIO), setup by QR deep link |
| 2026-12-02 | Back button and Settings fixes (Done always visible, never trapped) |
| 2026-12-02 | Layout **B2**: compact Room │ Outside grid (temp, humidity, PM2.5) so the clock gets more space |
| 2026-12-02 | Phone battery row under the readings |

Layout changes are mocked up in HTML and approved before they're built.
