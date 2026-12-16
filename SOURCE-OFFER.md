# RPG Player Android source and build instructions

The application is a fork of PadPort under GPL-3.0-or-later. See `LICENSE`. No commercial games or RPG Maker RTP files are included.

## Build this fork

Use JDK 17 and Android SDK 35. Set `JAVA_HOME` and `ANDROID_HOME`. From the repository root run:

```sh
python3 tools/fetch_rgss_engine.py
python3 tools/fetch_easyrpg_engine.py
./gradlew assembleRelease
```

The resulting arm64 APK is unsigned; sign it using your own Android release key. The same source can build a test-only x86 APK using `-PclassicX86Test`; x86 has EasyRPG but no RGSS or Gecko native engine.

## Engine and dependency sources

* EasyRPG 0.8.1.1 (GPL-3.0-or-later): [official source archive](https://easyrpg.org/downloads/player/0.8.1.1/easyrpg-player-0.8.1.1.tar.gz), [tag](https://github.com/EasyRPG/Player/tree/0.8.1.1), commit `78328fa29f465315291e161130e6682f69410370`. Includes Android front end, CMake configuration and notices. The native libraries are extracted unmodified from the engine's official Android release; only the SDL filename changes to keep the two players separate. `tools/fetch_easyrpg_engine.py` verifies the upstream APK digest before extraction.
* EasyRPG's [liblcf 0.8.1 source archive](https://easyrpg.org/downloads/player/0.8.1/liblcf-0.8.1.tar.gz) and [SDL 2.32.6 source](https://github.com/libsdl-org/SDL/tree/release-2.32.6). The [EasyRPG buildscripts](https://github.com/EasyRPG/Buildscripts), Android Gradle/CMake files and Player README describe the native build, dependencies and their licenses. The custom launcher host and shared SDL glue are in this repository.
* mkxp-z Android Reworked 1.0.2: [exact source commit](https://github.com/BookerRues9/mkxp-z-android-reworked/tree/a36f0d6d77dc84bd531f5c4ce2a88a15337e1e3f). That tree contains native dependency versions (`deps.json`), `app/jni/get_deps.sh`, build instructions and licenses. This fork applies the single `mediump` to `highp` shader precision change spelled out in `tools/fetch_rgss_engine.py`. See `app/src/main/assets/rgss/NOTICE.txt`.
* GeckoView 142.0.20250827004350 (MPL-2.0 and third-party licenses): [exact source revision from packaged `about:buildconfig`](https://hg.mozilla.org/releases/mozilla-release/rev/179e4da8d58fdece16dcbf164c80199917a5946e), not modified in this fork.
