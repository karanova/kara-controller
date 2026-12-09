# Kara Controller

**Turn an old Android tablet or phone into a CarPlay‑style Spotify remote.**

Kara Controller shows what's playing on Spotify — on your phone, computer, speaker or car — and lets you
control it from a big, dark, glanceable screen. No sound comes out of the device running Kara Controller;
it is a remote and a "now playing" display. It was made for a 2019 Android 6 tablet with 1 GB of RAM, so it
stays fast on old hardware.

[Türkçe README](README.tr.md)

<!-- Screenshots: add images to docs/ and link them here, e.g. ![Now Playing](docs/now-playing.png) -->

## Features

- **Now Playing** — large cover art over a full‑screen blurred copy of it (both cross‑fade when the song changes), seek bar, play/pause, previous/next, shuffle, repeat, volume
  (the device's volume keys control Spotify's volume), like/unlike, and swipe gestures on the cover.
- **Display mode** — full‑screen cover with a slowly moving background in the album's colours; the screen
  stays on only while charging.
- **Idle screen** — when nothing has played for a while: big clock and date over a slowly moving background,
  the weather for up to two cities (from [Open‑Meteo](https://open-meteo.com), no account or key; choose them in
  Settings → Weather), and the paused song with a play button. It fades away by itself when music starts; tap to
  close it. In Settings → Idle screen you can turn it off and choose when it opens (15 s–5 min with no music,
  1–10 min or never when paused), how long the screen stays on while charging (always, 2 h, 1 h, 30 min or not at
  all), moving colours or the blurred cover as background, and dimming at night (22:00–07:00).
- **Washed‑out screen fix** (Settings) — more contrast and colour for cheap TN panels that show everything pale.
- **Search** — songs, artists, albums and playlists, with artist and album pages. Before you type: recent
  searches and recently played covers (tap to play).
- **Library** — your playlists, Liked Songs and Recently Played.
- **Lyrics** — time‑synced lyrics from [LRCLIB](https://lrclib.net) (free, open lyrics database); tap a line to jump.
- **Up Next** and **Devices** — see the queue and move playback to another Spotify device.
- **Sleep timer** — pauses Spotify after 15–90 minutes.
- Dock on the left in landscape, at the bottom in portrait. Accent colour follows the album cover.
- Turkish and English interface (follows the device language).

## Requirements

- Android **5.0 or newer** (tested on Android 6).
- **Spotify Premium** — Spotify only allows Premium accounts to be controlled remotely.
- A free **Spotify developer app** of your own (takes two minutes, see below). Kara Controller has no
  shared Client ID: everyone uses their own, so there are no user limits or secrets to share.

## 1. Create your Spotify app

1. Go to <https://developer.spotify.com/dashboard> and sign in with your Spotify account.
2. Click **Create app** and fill in:
   - **App name / description:** anything, e.g. "My Kara Controller".
   - **Redirect URI:** `http://127.0.0.1:8890/callback` (exactly this, then click **Add**).
   - **Which API/SDKs are you planning to use?** tick **Web API**.
3. Accept the terms and **Save**.
4. Open the app's **Settings** and copy the **Client ID** (32 characters).
   You do **not** need the Client secret — Kara Controller uses PKCE and never asks for it.

The app is in *development mode*, which is fine: your own account can always use it. If someone else
should sign in with *your* app, add their Spotify e‑mail under **User Management** (development mode allows
only a few users — it's simpler for each person to create their own app).

## 2. Install

Download `KaraController.apk` from the [Releases](../../releases) page, open it on the device and allow
installing from unknown sources when Android asks. Or build it yourself (see below) and install with
`adb install -r KaraController.apk`.

## 3. Sign in

Open Kara Controller, enter your Client ID and choose one of the sign‑in options:

| Option | When to use it |
|---|---|
| **Sign in on this device** | The device's browser opens the Spotify login; afterwards you are sent back automatically. Works on most devices with an up‑to‑date browser. |
| **Sign in from phone or computer** | For old devices whose browser can't open the Spotify login. The app shows an address with a one‑time code, like `http://192.168.1.20:8890/K7QM2P`; open it on a phone or computer **on the same Wi‑Fi**. That page lets you enter the Client ID (no typing on the tablet), sign in on Spotify's own page, and paste the final address back. After approving, Spotify's tab shows *"This site can't be reached"* at 127.0.0.1 — that is expected; its address carries the one‑time code you paste. The browser labels the page "Not secure" because devices on a home network can't use https; it never asks for your password. |
| **USB (adb), no copy‑paste** | Connect the device to a computer, run `adb forward tcp:8890 tcp:8890`, tap *Sign in from phone or computer*, then open the address shown on the device with `127.0.0.1` instead of its IP (e.g. `http://127.0.0.1:8890/K7QM2P`) on the **computer**. Sign‑in completes by itself. Run `adb forward --remove tcp:8890` afterwards. |

After signing in, start playing something on any Spotify device (or pick one under **Devices**).
Settings (gear icon in the dock) has **Sign out**; signing out also lets you change the Client ID.

## Privacy

- Your Spotify tokens are stored only on the device (app‑private storage).
- The app talks only to Spotify (`accounts.spotify.com`, `api.spotify.com` and its image servers for cover art) and
  LRCLIB (`lrclib.net`, track name/artist for lyrics) and, only if you choose a weather city, Open‑Meteo
  (`api.open-meteo.com` with the city's coordinates, `geocoding-api.open-meteo.com` with the name you search).
  No analytics, no ads, no other servers.
- During sign‑in a small local web server listens on port 8890 — on `127.0.0.1` only, or, when you choose
  *Sign in from phone or computer*, for up to 10 minutes on your Wi‑Fi address too. In that case:
  - the helper page only opens with the random one‑time code shown on the device; other devices on the
    network get nothing, and after 20 wrong requests the server shuts down;
  - it never asks for your Spotify password (you type that only on `accounts.spotify.com`), loads nothing
    from the internet, and is sent with strict security headers (CSP, no framing, no referrer);
  - it stops as soon as sign‑in succeeds, and the device shows which account was signed in.
- The sign‑in code is useless without a secret (PKCE verifier) that never leaves the device, and
  Kara Controller never needs or asks for a Client secret.
- Use the phone/computer option only on a network you trust (your home Wi‑Fi), not on public Wi‑Fi.

## Build from source

No Gradle — a single shell script calls the Android build tools directly.

Requirements: JDK 17, Android SDK with `build-tools;34.0.0` and `platforms;android-23`, and a bash shell
(Git Bash on Windows).

```bash
sdkmanager "build-tools;34.0.0" "platforms;android-23"
bash build.sh                 # → KaraController.apk
adb install -r KaraController.apk
```

`build.sh` finds the SDK via `ANDROID_SDK`/`ANDROID_HOME` (or the default location) and signs with
`debug.keystore`, which it creates on first run. To sign with your own key:
`KEYSTORE=my.keystore KS_PASS=… KS_ALIAS=… bash build.sh`. Keystores are git‑ignored — keep yours safe,
updates must be signed with the same key.

### Code tour

| File | What it does |
|---|---|
| `ControllerActivity.java` | The whole UI (all views are built in code), Spotify Web API calls, sign‑in and the local sign‑in server. |
| `SpotifyClient.java` | Client ID, token storage and refresh, sleep timer. |
| `AuroraView.java` | The animated, album‑coloured background of display mode. |
| `Glyphs.java` | Line icons drawn in code (no image assets). |
| `Weather.java` | Weather and city search from Open‑Meteo for the idle screen. |
| `Slider.java` | Volume slider. |
| `L.java` | Turkish/English strings: `L.t("Türkçe", "English")`. |

### Known Spotify API limits (development‑mode apps, 2026)

- Songs inside playlists you don't own can't be listed (you can still play the playlist).
- Search and artist albums return at most 10 items per request.

## Contributing

Issues and pull requests are welcome. Please keep it light: no new dependencies, and test on an old device
if you can.

## License

[MIT](LICENSE).

Kara Controller is not affiliated with, endorsed or sponsored by Spotify. Spotify is a trademark of
Spotify AB. Lyrics are provided by [LRCLIB](https://lrclib.net).
