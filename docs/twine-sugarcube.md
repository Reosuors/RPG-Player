# Twine visual novels: first supported format

In the library, use **Add game** and choose the folder containing one published Twine 2 **SugarCube 2.37** HTML story. The HTML file can keep its published filename. Its local image, audio and other web assets should stay beside it with their original relative paths. No unpacking, runtime download, engine selection, or RPG-style controller setup is needed for this format. The library labels it **Twine / SugarCube**.

Tap choices on the original page. **Previous** and **Forward** use the story's own history if offered. Forward can also continue through one visible standard passage link, but never chooses among multiple actions. **Saves** opens SugarCube's own save UI. The app options set reading text size or return to the library. Each folder has its own browser origin and save storage; copying an export to a different folder does not copy its saves. No game files are edited and no native RPG Player interface is exposed to the story.

Tap **Arabic** to translate eligible visible English passage text and choice labels with the same local English-to-Arabic model used by RPG Player. If that model is missing, the app offers the one-time download first. Reading and choices stay available while lines arrive. **Original** restores unchanged visible text. The adapter does not translate images, video, audio, canvas text, hidden nodes, long/unsupported lines, or custom game menus. Complex formatting and custom story behavior may leave some text untranslated. The stock engine's script remains responsible for game state, branching and saves. Local HTML exports that require external sites, embedded frames, browser workers, or remote assets are outside this offline mode.

Verified engine fixture: the upstream [SugarCube 2.37.3 Twine 2 release](https://github.com/tmedwards/sugarcube-2/releases/tag/v2.37.3) with an original four-passage story. No engine or sample game is bundled. Older SugarCube, other Twine story formats (including Harlowe), Tyrano and Ren'Py are not covered by this adapter. A real Android/WebView install and device test is a separate gate; browser and native-model host results are not a handset test.

## Reproduce the browser and offline-model probe

Obtain the unchanged `format.js` inside the Twine 2 ZIP from the linked release, and the same files used by `DialogueModelPack`. Use a Chromium browser, Python with Pillow and websocket-client, JDK 17 with the desktop ONNX Runtime JAR (not the Android AAR), and org.json. Without building an APK:

```sh
mkdir -p /tmp/twine-probe-classes
javac -encoding UTF-8 -cp "$ORT_JAR:$JSON_JAR" -d /tmp/twine-probe-classes \
  app/src/main/java/pl/padport/app/{MarianInference,MarianTokenizer}.java \
  tests/TwineTranslationProbe.java
python tests/twine-browser-probe.py \
  --format /path/to/format.js --model /path/to/verified/en-ar \
  --classpath "/tmp/twine-probe-classes:$ORT_JAR:$JSON_JAR" \
  --output /tmp/twine-evidence
```

The probe templates a local story using the unmodified runtime, serves it with the Java client's CSP on loopback, passes actual model replies through the same JavaScript contract, tests real finger input, independent saves, original text and stale outputs, and captures the translated game's browser pixels. It does not run the Android activity or its document picker.
