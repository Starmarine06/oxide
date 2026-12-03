# Linux port and Music Together (Jam): work log

What was done to make Oxide work on Linux, how it was tested, and what is still open.

## Linux support

- **Packages:** `.deb`, `.rpm` and `.AppImage` build from one WSL Ubuntu build (`tauri build --bundles deb,rpm,appimage`).
  - `.deb` depends on `libwebkit2gtk-4.1-0`, `libgtk-3-0`, `xdg-utils`, `gstreamer1.0-plugins-good/bad/libav`; recommends the Noto fonts. `libappindicator3-1` was dropped (redundant).
  - `.rpm` depends on `xdg-utils`. AppImage bundles nothing extra: codecs, fonts and `xdg-utils` must be installed by the user (see README "Linux requirements").
- **`linux_env.rs`** (runs before the webview exists):
  - sets `WEBKIT_DISABLE_DMABUF_RENDERER=1` on WSL and the NVIDIA proprietary driver;
  - on a Wayland session that also has Xwayland, sets `GDK_BACKEND=x11` (unless the user set it), because only X11 allows click-through, always-on-top, no taskbar entry and global hotkeys;
  - warns once if `xdg-open` is missing, with the install command for the distro;
  - the "Wayland blocks hotkeys" toast only shows when really running native Wayland.
- **Deep links:** `oxide://` registered via `tauri-plugin-deep-link` (installed packages register it; AppImage registers at startup if `xdg-mime` exists).
- **CLI:** `oxide --quit` and `oxide --toggle-overlay` (for Wayland users who bind a system shortcut).
- **User agent:** the Chrome user-agent override is off (`config.rs`), which fixed sign-in problems and codec detection on WebKitGTK. A codec hint was added in `window.rs`.

## On-screen display (overlay) on Linux

- Opens 4 s after startup on Linux (the window manager needs time), immediately elsewhere.
- Click-through is set after the window is shown (`set_ignore_cursor_events(true)`).
- X11 window type hint `DOCK` (via `gtk`, `run_on_main_thread`) stops GNOME shrinking the overlay to the work area and keeps it out of the taskbar.
- Edit mode: the Done/Reset bar sits 46 px lower on Linux (`body.linux .editbar`) so GNOME's top panel does not cover it.

## Shortcut changes

- Picture-in-picture keeps Ctrl+Shift+P.
- Downloader "Download this playlist or album" moved to Ctrl+Alt+D (it clashed with PiP). The offline-library hint text was updated.

## Music Together (Jam)

- State relays through a private topic on ntfy.sh (`jam.rs`, `music_together.rs`, `scripts/plugins/music-together.js`).
- Start a Jam gives a code and an `oxide://join/...` link; opening the link shows a "Join this Jam?" dialog.
- Not yet verified: two real instances staying in sync (the user tests this).
- Idea, not started: replace ntfy.sh with iroh if it proves better.

## How it was tested

Ubuntu 24.04 GNOME Wayland VM in VirtualBox (3D off, 4 GB RAM), driven with `VBoxManage guestcontrol`, screenshots and `xdotool`.

Verified working: overlay (shows, click-through, topmost, no taskbar entry, edit layout incl. drag and Done, Ctrl+Alt+O), playback with synced Hindi/Punjabi lyrics, menus, settings window, offline library, downloader (yt-dlp fetch, file plus `.lrc` saved), API server (volume JSON, play 204, auth dialog), PiP, equalizer, speed, video quality, captions, precise volume, clock, record player, visualizer, global-shortcuts and output-device menus, hide to tray and restore, audio actually playing. 34 unit tests pass.

Not tested: tray menu (GNOME panel cannot be clicked remotely), Discord, Last.fm/ListenBrainz sign-in, Lumia, Amuse, crossfade, skip silences, SponsorBlock, audio compressor, Proxy, global shortcut binding, `.rpm` on Fedora, the AppImage, two-instance Jam.

Known quirks: GNOME shows "... is ready" popups for new windows; the desktop Home icon can draw over the window corner after restore from tray.

## Builds

Windows installer and the three Linux packages were built unsigned-by-CI and then signed locally with `~/.tauri/oxide.key` (matches the config's public key, no password). Test builds use `--config` to turn off `createUpdaterArtifacts`.

## Still to do

- `.rpm` test on Fedora, AppImage test, CI matrix in `.github/workflows/build.yml`, handling of old releases, Arch container test.
- Two-instance Jam test, then the iroh experiment.
