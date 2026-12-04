# Oxide for Android

A YouTube Music app for Android with Oxide Jam: listen together with someone on
their phone or on desktop [Oxide](https://github.com/Starmarine06/oxide).

## Get it

Download `Oxide-android-arm64.apk` from the newest `android-v` release on the
[releases page](https://github.com/Starmarine06/oxide/releases). It needs a
64-bit ARM phone. The app tells you when a newer version is out.

## Build

You need Android Studio (or its JDK and SDK), an NDK and Rust.

```
rustup target add aarch64-linux-android x86_64-linux-android
NDK_HOME=/path/to/ndk bash oxide-jam-android/build-android.sh
./gradlew :app:assembleFossMobileArm64Release
```

Release builds need your own signing key in `local.properties`.

## Release a new version

1. Raise `versionName` and `versionCode` in `app/build.gradle.kts`.
2. Build the release APK and name it `Oxide-android-arm64.apk`.
3. Publish it on a release tagged `android-vX.Y.Z`, not marked as latest.

Sign every version with the same key, or phones cannot update.

## Credit and licence

This is built on [AuraMusic](https://github.com/TeamAuraMusic/AuraMusic) and is
free software under GPL-3.0. See `LICENSE`.
