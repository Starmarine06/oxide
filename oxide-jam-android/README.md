# Oxide Jam for Android

The Jam from desktop Oxide, built as a Rust library for this app. Kotlin in
`app/src/main/kotlin/com/auramusic/app/oxidejam/` only connects it to the
player and draws the screen.

## Build

The Jam protocol is the `oxide-jam` crate on the `main` branch of
[oxide](https://github.com/Starmarine06/oxide). Cargo fetches it for you.

Install the Android Rust targets once:

```
rustup target add aarch64-linux-android x86_64-linux-android
```

Build the native library, then the app as usual:

```
NDK_HOME=/path/to/ndk bash oxide-jam-android/build-android.sh
./gradlew :app:assembleFossMobileArm64Debug
```

Without the library the app still builds and runs, and the Jam screen says it
isn't included.

## Test

```
cargo test
```

`cargo run --example peer -- requests.txt` plays the other person in a Jam from
your computer. Add one JSON request per line to the file, for example
`{"op":"join","code":"oxide-..."}`, and write `quit` to stop.
