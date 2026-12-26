# RPG Player Android source and build instructions

The application is a fork of PadPort under GPL-3.0-or-later. See `LICENSE`. No commercial games or RPG Maker RTP files are included.

## Build this fork

Use JDK 17, Android SDK 35 and Python 3.12 for the two Ren’Py packs. Set `JAVA_HOME` and `ANDROID_HOME`. From the repository root run:

```sh
python3 tools/fetch_rgss_engine.py
python3 tools/fetch_easyrpg_engine.py
python3 tools/fetch_dialogue_runtime.py
python3.12 tools/fetch_renpy_runner.py
python3.12 tools/fetch_renpy_runner.py --version 8.5.3 --output app/src/main/assets/renpy-apk-runtime-8.5.3
./gradlew -PrequireApkContentRunner assembleRelease
```

The resulting arm64 APK is unsigned; sign it using your own Android release key. The same source can build a test-only x86 APK using `-PclassicX86Test`; x86 has EasyRPG but no RGSS or Gecko native engine.

## Engine and dependency sources

* EasyRPG 0.8.1.1 (GPL-3.0-or-later): [official source archive](https://easyrpg.org/downloads/player/0.8.1.1/easyrpg-player-0.8.1.1.tar.gz), [tag](https://github.com/EasyRPG/Player/tree/0.8.1.1), commit `78328fa29f465315291e161130e6682f69410370`. Includes Android front end, CMake configuration and notices. The native libraries are extracted unmodified from the engine's official Android release; only the SDL filename changes to keep the two players separate. `tools/fetch_easyrpg_engine.py` verifies the upstream APK digest before extraction.
* EasyRPG's [liblcf 0.8.1 source archive](https://easyrpg.org/downloads/player/0.8.1/liblcf-0.8.1.tar.gz) and [SDL 2.32.6 source](https://github.com/libsdl-org/SDL/tree/release-2.32.6). The [EasyRPG buildscripts](https://github.com/EasyRPG/Buildscripts), Android Gradle/CMake files and Player README describe the native build, dependencies and their licenses. The custom launcher host and shared SDL glue are in this repository.
* mkxp-z Android Reworked 1.0.2: [exact source commit](https://github.com/BookerRues9/mkxp-z-android-reworked/tree/a36f0d6d77dc84bd531f5c4ce2a88a15337e1e3f). That tree contains native dependency versions (`deps.json`), `app/jni/get_deps.sh`, build instructions and licenses. This fork applies the single `mediump` to `highp` shader precision change spelled out in `tools/fetch_rgss_engine.py`. See `app/src/main/assets/rgss/NOTICE.txt`.
* GeckoView 142.0.20250827004350 (MPL-2.0 and third-party licenses): [exact source revision from packaged `about:buildconfig`](https://hg.mozilla.org/releases/mozilla-release/rev/179e4da8d58fdece16dcbf164c80199917a5946e), not modified in this fork.

* Ren’Py Web 8.6.2 (`8.6.2.26112614`): [matching upstream source archive](https://github.com/renpy/renpy/releases/download/8.6.2.26112614/renpy-8.6.2-source.tar.bz2), SHA-256 `dc2a8a31eaa5bbe9f9a28445f226e894baeeed423af85deb8321c547d399bd0d`.
* Ren’Py Web 8.5.3 (`8.5.3.26051504`): [matching upstream source archive](https://github.com/renpy/renpy/releases/download/8.5.3.26051504/renpy-8.5.3-source.tar.bz2), SHA-256 `4fd3d7bca7349b0d182830d3cdcf65940fa32e66be1aea0b3690e048be6282a5`.

The verified Ren’Py release archives provide the WebAssembly runtime and upstream dependency sources. The checked-in `tools/fetch_renpy_runner.py` pins the exact SDK and Web archives and shows the bootstrap compilation and the local HTML change. Both packs carry the corresponding `UPSTREAM-LICENSE.txt` inside the APK. Ren’Py and its components retain their [upstream MIT, LGPL and other licenses](https://www.renpy.org/doc/html/license.html). No sample or third-party game files are distributed with RPG Player.

## Private phone-test preview

`./gradlew :app:assemblePreview` builds the ARM64 preview with Android's local
test signer. The preview installs as `pl.padport.rpgplayer.preview` next to
the stable app, with a separate game library, settings, and app-private save
store. It is for installation testing, not a signed production update. The
desktop dialogue prototype is not bundled in this APK.

`./gradlew :app:assemblePreview -PcompactPreview` creates a smaller ARM64
preview. It uses Android System WebView for MV/MZ in place of GeckoView.
EasyRPG and mkxp-z remain included. The stable application is unchanged.

## Offline dialogue translation

ONNX Runtime Android 1.22.0 (MIT; [source and build instructions](https://github.com/microsoft/onnxruntime/tree/v1.22.0)) is an unmodified CPU inference dependency. `tools/fetch_dialogue_runtime.py` fetches the verified Android artifact. The optional model is Helsinki-NLP OPUS-MT English-to-Arabic, converted to quantized ONNX by [client-onnx-hub](https://huggingface.co/client-onnx-hub/opus-mt-en-ar/tree/692f14c2c2c98e27f627bbf572076bf9a7dda345), Apache 2.0, downloaded only after approval inside the app. Model attribution is in `app/src/main/assets/dialogue/NOTICE.txt`. No game dialogue is sent to that server. See `DialogueModelPack.java` for the pinned files.
