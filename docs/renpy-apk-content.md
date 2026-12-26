# Ren'Py game files from an Android APK

The source-only Add Game option reads one user-selected `.apk` through Android's Storage Access Framework. It does not install the APK or use its manifest as app configuration, DEX, native libraries, private runtime ZIP, or cached bytecode. A compatible game is loaded on a separate, app-owned Web runtime. Sharing, accessibility services, app permissions, and general Android APK execution are outside this feature.

## Runtime packs

Use Python 3.12 and the existing pinned generator. Keep the two outputs separate:

```sh
python3.12 tools/fetch_renpy_runner.py
python3.12 tools/fetch_renpy_runner.py --version 8.5.3 --output app/src/main/assets/renpy-apk-runtime-8.5.3
```

`-PrequireApkContentRunner` checks that both manifests are present. Each launch verifies the whole selected app-owned runtime pack against its manifest. The two runtime roots and version keys are fixed in source; the APK provides only an exact version marker. A missing or mismatched runtime fails closed. Keep each generated `UPSTREAM-LICENSE.txt` and provide the exact upstream source for every included runtime if distributing a build. Do not include sample or user APKs, game assets, or saves in the build.

## Limits and save identity

The picker retains read permission only. Input is copied to a bounded app-private scratch file for ZIP random access, then deleted; mounted game data is rebuilt on launch and the temporary staged ZIP is deleted when the WebView closes. The original document is not edited. The compressed package limit is 256 MiB and the admitted uncompressed game files are bounded to 96 MiB. ZIP64 and multi-disk archives, unsupported versions, and APKs without the expected stock asset layout are rejected. A game that needs Android interfaces or data from another install/split may not work.

An APK's byte fingerprint determines its library ID and separate synthetic story origin. Reopening checks that the selected file still matches. Reselecting a byte-identical copy preserves the story's origin; a changed APK is a new entry and does not silently inherit an earlier entry's saves. Ren'Py Web and PC folder origins are unchanged.

For a canvas text field that does not show a keyboard, open the player menu, choose **Type text**, enter text, and tap **Insert**. This sends text to the current game input without pressing its confirmation button. Test this on Android hardware before calling the picker, keyboard, or save lifetime ready. The developer browser harness verifies the event against one retail 8.5.3 sample and proves that a save can be opened from the game menu after leaving and reopening the same origin. It also verifies in-place Arabic rendering on one actual narration line; it is not translation quality or APK-choice coverage.
