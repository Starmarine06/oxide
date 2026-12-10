# iOS port map (branch android-app, 2026-12-10)

Goal: Android app's design and features on iPhone, sideloaded. No Mac; build on GitHub macOS runners.
Recommended: Kotlin Multiplatform + Compose Multiplatform. Line counts are approximate.

## Layout
- `app` main: 132k lines Kotlin. ui/screens 41k, ui/component 16k, ui/menu 10k, video 10k, playback 10k (MusicService.kt 5.9k).
- `innertube` 11k: OkHttp, java.*, NewPipeExtractor.
- Lyrics and service modules (betterlyrics, rush, lrclib, kugou, etc.): small, need Java calls and Ktor engine swapped.
- `oxide-jam-android`: ~1k lines Rust, JNI only in lib.rs. Needs a C ABI and staticlib.
- Drop: Android TV code, previewprobe, kizzy.

## Blockers
1. NewPipeExtractor (Java + Rhino) does signature/n-param work. Needs a JavaScriptCore/WKWebView replacement.
2. PoToken runs in a WebView (`playback/potoken/`); interface `PoTokenProvider.kt` allows a WKWebView version.
3. Media3 playback (~71 files): rebuild on AVPlayer/AVAudioEngine. Prefer AAC over Opus/WebM.
4. Hilt (~73 files) to Koin. Room and DataStore support KMP. Resources move to Compose resources.

## No iOS equivalent
Lock-screen activity/overlay, background wake word, in-app APK updates, exact alarms that start music.

Stream resolver: `app/.../utils/YTPlayerUtils.kt`.
