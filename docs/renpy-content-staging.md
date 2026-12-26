# Experimental Ren'Py desktop and Android game-content staging

This prototype is not in RPG Player 2.4.9. It is an unconnected Java core and host proof, not a working Android picker or a guarantee for a particular commercial release. The engine runs the game's compatible story code inside an isolated, no-native-bridge Web/WASM runtime. The import is offline and does not change the original game files. It does not run an EXE, start an APK or load the original app's Android bytecode, Python interpreter, or native libraries.

## What was tested

The official [Ren'Py 8.6.2 SDK](https://github.com/renpy/renpy/releases/tag/8.6.2.26112614) distributed *The Question* as a standard Windows/Linux zip with a root EXE, compiled `.rpyc` files and the original art inside a stock `.rpa` archive. The Java stager copied 107 story and asset members byte for byte, used only a pinned upstream bootstrap, and ran the result under the stock engine. A real finger gesture selected the Arabic-covered choice and the game branched correctly. Local Marian output was calculated beforehand for the host replay, not online. The title, story, art and choice actions were genuine. No Windows binary was executed. This is browser testing, not Android performance or persistence proof.

An independent author-distributed Ren'Py APK, [Our Personal Space 1.23](https://github.com/qirien/personal-space/releases/tag/1.23), was inspected as inert data only. It has the stock loose game assets and compiled scripts in the ordinary `assets/x-game/` layout, but its legacy Python 2 runtime and about 160 MiB of game data are outside this narrower prototype. There is no verified compatible Android-game APK launch yet. The alternate Android path currently has synthetic layout/unit tests, not a successful modern signed APK proof.

## Scope and limits

- Desktop: the selected folder or already identified ZIP root must have a top-level Windows launcher and `game/script_version.txt` for Ren'Py 8.6.2. `game/` must contain compiled scripts or ordinary archives and supported local assets. An EXE by itself and non-matching versions are rejected. Desktop launch binaries, libraries, saves and caches are not copied.
- Android package input: only ordinary, complete local game content in the exact stock prefixed asset layout is a candidate. The stock private bootstrap is recognized by filename but never opened or used by the stager. A known game script marker for 8.6.2 is required. Split stores, Play Asset Delivery, custom packaging and games that need Android-specific native modules are not supported by this path.
- The importer writes a new game archive in app-private storage with a separately pinned engine bootstrap; it does not unpack untrusted entries into the filesystem. File names, sizes, duplicates and folder shadows are checked. It refuses more than 4,000 game files or 96 MiB of pre-compression game content in this early staging profile. A partially staged file never replaces the current output.
- Rendering limitations still match [Ren'Py Web](renpy-web.md): no store services, custom capture hooks or arbitrary script-to-native privileges. Choosing a game is still a choice to run its story code as a game inside this sandbox, so only games from known sources should be opened.

## Host replay

1. With the official SDK, create a Windows/Linux PC build of *The Question* via `launcher distribute --package pc`. For the archived art/compiled-scripts-only proof, use a test-project copy and configure the stock image archive and `.rpy` exclusions with the official [distribution settings](https://www.renpy.org/doc/html/build.html).
2. Separately build the SDK's Web proof. From this **trusted** SDK output prepare a bootstrap ZIP containing only stock `main.py` and `renpy/`. Keep the exact SHA-256 of this bootstrap in the test manifest. Do not prepare bootstrap or interpreter files from an imported desktop or APK package.
3. Run `tests/RenPyContentStageProbe.java` as a host Java helper with `DESKTOP`, path to the official desktop zip, zip root including its trailing slash, path to the trusted bootstrap zip, bootstrap SHA-256, and output path for `game.zip`. Serve that output with the official stock Web runner and run the [browser smoke test](renpy-web.md). The test must prove an actual dialogue and branch; a successfully constructed archive by itself is not playback proof.

Before turning this on in the Android UI, provision the verified runtime and apply the upstream licenses, wire read-only folder and ZIP sources, add disk-space and import progress checks, tie saves to each imported game, and test load, audio, translation and older Android WebView on actual ARM64 hardware.

## Desktop Add Game

Run `python tools/fetch_renpy_runner.py` before building with desktop support. It uses the official [Ren'Py 8.6.2 release](https://github.com/renpy/renpy/releases/tag/8.6.2.26112614), verifies both archives against fixed SHA-256 digests, and stages only upstream runtime files and license notices. Use `--sdk` and `--web` for existing archives. Neither the SDK nor any user game is checked in. The official release also provides upstream source. An app build without the generated pack does not accept desktop folders.

Extract the full PC game and choose the folder containing its root `.exe` and `game/` subfolder. The `.exe` is a clue only; the app does not open its bytes. The marker must be exactly the expected 8.6.2 script version. Up to 96 MiB of eligible game files can be staged. Native plugins, APK imports, large games and other versions are not supported by this route. A compatible marker is necessary, not a guarantee that a particular game's custom scripts run.

The app retains a read grant, writes no files to the original game directory, and excludes desktop folders from the PC cleanup flow. Each launch stages one bounded archive in the app cache, after verifying the app-bundled runner, and removes it after the activity ends. Local WebView storage is scoped to the desktop game's own stable origin, separate from Ren'Py Web and other games. The desktop origin exposes only the runner files and generated game archive. No native JS bridge, remote URL, user-supplied HTML or service worker is part of the desktop route.
