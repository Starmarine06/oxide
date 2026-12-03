# Oxide

A YouTube Music desktop app written in Rust with [Tauri 2](https://tauri.app).

> **Inspired by [Pear Desktop](https://github.com/pear-devs/pear-desktop)** (formerly th-ch/youtube-music). Oxide is a Rust rewrite of its idea: the same plugin set, the same API-server routes and the same integrations, rebuilt on Tauri instead of Electron. Huge thanks to the Pear Desktop team and contributors. If you'd rather have the original, go use theirs.

The Windows installer is about 3 MB. It uses the browser engine your OS already ships (WebView2 on Windows, WKWebView on macOS, WebKitGTK on Linux), so the app idles at around 60 MB of RAM.

## What you get

- **Its own window.** A frameless, dark title bar holds the App, Navigation, Playback, Plugins and Options menus. Hide the menus from Options and press Alt to bring them back. Every menu item has its keyboard shortcut listed next to it.
- **Media keys and OS controls.** Windows media overlay, macOS Now Playing and Linux MPRIS, all with cover art.
- **Tray icon.** Close hides to the tray (optional), and the tray menu covers playback.
- **Stays signed in.** One persistent browser profile, kept across restarts and updates.
- **Updates itself.** Oxide checks GitHub Releases at startup and every 6 hours, then asks before updating. The update is signed, installs itself and restarts the app.

**Low resource mode** (Options menu, tray or Settings) turns off the visualizers and the spinning record without changing your setups. A hidden or minimised window stops rendering either way.

## Plugins

Turn each one on or off under **Plugins**. Changes apply instantly with no restart. Plugins with settings get a submenu.

| Plugin | What it does |
|---|---|
| Ad blocker | Strips ads out of player responses, skips any that slip through, hides Premium banners |
| Album actions | Like, dislike or clear every song on an album or playlist |
| Album colour theme | Tints the app with colours from the current album art |
| Ambient mode | Soft glow from the artwork or video around the player |
| API server | HTTP remote control on port 26538, compatible with Pear Desktop's `/api/v1` clients |
| Amuse | Now-playing feed for the Amuse widget |
| Audio compressor | Evens out loud and quiet parts (light, medium or strong) |
| Captions | Choose a captions track, with an optional auto-on |
| Clock | A clock in the top bar |
| Crossfade | Fades songs out and in instead of cutting |
| Custom output device | Send audio to a specific speaker or headset |
| Disable autoplay | Songs start paused |
| Discord Rich Presence | "Listening to" with cover, progress bar and a link |
| Do not track | Blocks telemetry and ad tracking but keeps your listening history |
| Downloader | Saves the current song as MP3, M4A, Opus, FLAC or WAV via yt-dlp |
| Equalizer | 10 bands with presets (Bass boost, Vocal, Rock, Late night and more) |
| Exponential volume | Makes low volumes easier to pick |
| Global shortcuts | System-wide hotkeys for play, next, previous, volume, like and show window |
| Lumia Stream | Now-playing feed for Lumia Stream |
| Music Together | Listen in sync with friends using a share code |
| Navigation arrows | Back and forward buttons in the top bar |
| Notifications | Desktop notification on song change |
| Performance boost | Throttles background timers to cut CPU use |
| Picture-in-picture | Shrinks Oxide to a small player that stays on top (Ctrl+Shift+P) |
| Playback speed | 0.25× to 3× with presets |
| Precise volume | Scroll on the player for 1% steps, with an on-screen readout |
| Proxy | Route traffic through an HTTP or SOCKS5 proxy |
| Record player | The artwork spins on a turntable, on the player page and in the offline player |
| Scrobbler | Last.fm (connect in your browser) and ListenBrainz (token) |
| Skip disliked songs | Dislike a song and it's gone |
| Skip silences | Jumps over long silent stretches |
| SponsorBlock | Skips intros, outros and talking in music videos |
| Song / video switch | Flip between a song and its music video, or hide video completely |
| Synced lyrics | Time-synced lyrics from LRCLIB in a side panel (Ctrl+L) |
| Taskbar media controls | Previous, play/pause and next buttons in the Windows taskbar preview |
| Transparent player | See-through Acrylic or Mica window (Windows 11) |
| Tuna OBS | Now-playing feed for OBS via Tuna |
| Unobtrusive player | Starting a song doesn't take over the screen |
| Video quality | Pick the video quality for music videos |
| Visualizer | Bars, Radial or Aurora visuals in the player, coloured from the album art |

The only Pear Desktop plugin not ported is **Touch Bar**. Tauri has no API for the MacBook Touch Bar, which Apple has also discontinued. Music Together relays state through a private topic on ntfy.sh instead of WebRTC, because YouTube Music's security policy blocks WebRTC signaling inside the page.


## On-screen display

**Ctrl+Alt+O** shows and hides it from any app (change it in Settings). Oxide reopens it at startup if it was showing when you quit.

**Profiles** save a whole setup under a name: position, layout, what shows, colours, visualizer and display. Make them in Settings, then switch from Settings, the menus, the tray, or with **Ctrl+Alt+Shift+O**, which steps to the next one. Changes you make go to the profile that's active. Three presets come built in (Main, Chill and Vinyl): change them freely, and **Reset preset** in Settings puts one back.

While [TabDash](https://github.com/Starmarine06/TabDash)'s Screens off covers the display it's on, it hides itself and comes back afterwards. Turn that off with **Hide when the screen is off** in Settings.

## Build it yourself

You need Rust (stable), Node 18+ and the [Tauri system packages](https://tauri.app/start/prerequisites/).

```sh
npm install
npm run dev      # debug build
npm run build    # installers in target/release/bundle/
cargo test       # unit tests
```

## Linux requirements

YouTube Music streams AAC and Opus, and WebKitGTK only plays them with the GStreamer codec packages installed. The `.deb` pulls them in for you. For the AppImage or `.rpm`, install them yourself or you'll get a window with no sound:

- Debian, Ubuntu: `sudo apt install gstreamer1.0-plugins-good gstreamer1.0-plugins-bad gstreamer1.0-libav`
- Fedora (RPM Fusion enabled): `sudo dnf install gstreamer1-plugins-good gstreamer1-plugins-bad-free gstreamer1-libav`
- Arch: `sudo pacman -S gst-plugins-good gst-plugins-bad gst-libav`

Oxide opens links and folders with `xdg-open`, and registers `oxide://` Jam links with `xdg-mime`. Both come from `xdg-utils`, which the `.deb` pulls in. On a minimal install without it, install it yourself (`sudo apt install xdg-utils`, `sudo dnf install xdg-utils`, `sudo pacman -S xdg-utils`).

Lyrics in Hindi, Tamil, Thai, Korean, Arabic and most other non-Latin scripts show as empty boxes unless the system has fonts for them. The `.deb` recommends the Noto fonts. Elsewhere, install them yourself:

- Debian, Ubuntu: `sudo apt install fonts-noto-core fonts-noto-cjk fonts-noto-color-emoji`
- Fedora: `sudo dnf install google-noto-sans-fonts google-noto-sans-cjk-fonts google-noto-color-emoji-fonts`
- Arch: `sudo pacman -S noto-fonts noto-fonts-cjk noto-fonts-emoji`

## Settings

Settings are stored in `config.json` (**App > Open config folder**):

- Windows: `%APPDATA%\dev.oxide.music\`
- macOS: `~/Library/Application Support/dev.oxide.music/`
- Linux: `~/.config/dev.oxide.music/`

The browser profile, which holds your sign-in, lives in the matching local app-data folder under `profile/`.

## License

MIT. Pear Desktop's license is in `LICENSE-UPSTREAM`. The Discord application ID and the Last.fm API key come from Pear Desktop.
