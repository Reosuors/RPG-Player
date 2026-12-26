# Ren'Py Web visual novels

Add Game can recognize the extracted Web/HTML5 export of a Ren'Py game. Select the folder containing `index.html`, `renpy-pre.js`, `renpy.js`, `renpy.wasm`, `renpy.data` and `game.zip`, and leave any `game/` assets beside them. Selecting a parent with several extracted games also works through folder scanning. The Web export's inner `game.zip` stays zipped. This is not a launcher for PC builds, Android APKs, raw `.rpa`/`.rpyc` files, or a plain copy of a hosted game's web page. `game.zip` is capped at 128 MiB and `index.html` at 512 KiB. Web compatibility varies by game; the tested runner is Ren'Py 8.6.2, not a promise for older or differently packaged exports. Only local assets can load.

Use normal touch to make choices. Back can roll back when permitted by the game's rules, Next advances standard dialogue without choosing a branch, and Saves opens the game's own menu. Ren'Py's normal in-game saves remain tied to the selected folder's isolated browser origin. Platform PWA, cloud services, external assets and external save import/export are not covered.

After downloading the local translation model from inside the app, Arabic covers the original English display area on supported standard dialogue and choice buttons. Touch still goes to the same underlying choice. Original removes the covers. Drawn-image text, custom screens that do not provide a clear text location, ambiguous overlapping or transformed layouts, and translations that would be too large to fit are left unchanged. The translation overlay never edits the story, the canvas, the choice actions, or the save files. No story text is sent to a translation service.

## Verification

The production import marker unit tests use stock export filenames, HTML marker samples, and archive headers. The browser smoke test replays the official SDK demo *The Question* with the app's content policy and actual display adapter. It requires Python `websocket-client`, a Chromium-based browser, and a locally available English-to-Arabic model and host translation helper. Generate the demo export using the official SDK; do not commit exported games or model files to this repo.

```sh
# In the official Ren'Py 8.6.2 SDK folder, after installing its Web runtime:
./renpy.sh launcher web_build "$PWD/the_question" --destination /absolute/path/to/export
# From this repository, after building the existing tests/TwineTranslationProbe.java helper:
python tests/renpy-web-browser-probe.py \
  --export /absolute/path/to/extracted-export --model /path/to/model \
  --classpath '/path/to/classes:/path/to/onnxruntime.jar:/path/to/json.jar' \
  --output /tmp/renpy-web-proof
```

This verifies a real Web export in a mobile-sized browser with emulated touch and the host build of the app's translator. It does not substitute for Android WebView and device storage, memory, EGL or audio tests. The Web export includes its upstream engine; source and distribution details are at [Ren'Py 8.6.2](https://github.com/renpy/renpy/releases/tag/8.6.2.26112614) and [Ren'Py Web documentation](https://www.renpy.org/doc/html/web.html).
