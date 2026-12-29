# Offline dictation checks

Use a non-commercial local test machine. Silero v5.6 Russian weights are subject to
[Silero's terms](https://github.com/snakers4/silero-models) (CC BY-NC 4.0).
[Kokoro 82M](https://huggingface.co/hexgrad/Kokoro-82M) uses Apache 2.0 weights.
[ONNX conversion and voices](https://github.com/thewh1teagle/kokoro-onnx).
No TTS package, voices or generated recordings ship in the APK.

Run from the repository root in an x64 Visual Studio developer PowerShell with JDK 17
(JAVA_HOME), Android SDK 36, Rust (edition 2024) and Python 3.13. Put all generated
files outside the checkout. The parser-only commands use the Python standard library.
Rebuild the classpath after editing Kotlin.

```powershell
$work = Join-Path $env:TEMP unforget-speech
python -m venv "$work/venv"
$py = "$work/venv/Scripts/python.exe"
.\gradlew.bat -I tools/speech/classpath.gradle :app:speechClasspath
& $py tools/speech/generate.py en "$work/set"
& $py tools/speech/run.py "$work/set/en-text.jsonl" "$work/parser.jsonl" --split dev
```

Run `& $py tools/speech/test_speech.py` with NumPy and SciPy installed to check
the generators, the WAV format and phone ZIP import without loading any models.

For audio, use a verified Unforget Beta source ZIP from a release with the same
TinyASR revision as native/build.sh. Check SHA256SUMS before building. The ZIP
supplies TinyASR and compressed model assets. The local checkout supplies the JNI
bridge, review logic and app code. Rebuild the desktop library after native edits.

```powershell
& $py -m pip install kokoro-onnx==0.7.0 scipy==1.18.1
& $py -m pip install torch==2.16.0 --index-url https://download.pytorch.org/whl/cpu
& $py tools/speech/native.py "$work/Unforget-Beta-source.zip" "$work/native"
& $py tools/speech/generate.py en "$work/set" --models "$work/tts" --download
& $py tools/speech/generate.py ru "$work/set" --models "$work/tts" --download
& $py tools/speech/run.py "$work/set/en-af_heart.jsonl" "$work/heart.jsonl" --native "$work/native" --jobs 3
& $py tools/speech/run.py "$work/heart.jsonl" "$work/reparsed.jsonl"
```

- Only `--download` fetches missing TTS models. Check the pinned hashes before changing
  them. The Silero package contains executable code. Keep the models and WAV cache local.
  Rerun generation to fill missing files. Keep the original WAVs for paired comparisons
  across revisions, since synthesizers and hosts can vary. Use a fresh directory after
  changing synthesis settings. Each manifest is replaced when complete.
- The default is four voices per language. Use `--voices baya` for one Russian voice,
  `--limit 10` for a smoke run, or `--extra` for additional controls and recurrence
  checks (separate manifests ending in -extra.jsonl). For a separate round use
  `--challenge --voices xenia` for Russian and `--challenge --voices af_bella bm_fable`
  for English. Omit `--models` for plain text.
- Each line contains a language, a reference instant, a family, a split and an answer
  key. The first six columns follow the app's dictation format in
  app/src/main/res/raw/corpus_ru.txt. An optional seventh column checks the full
  recurrence encoding including selected weekdays and intraday bounds. Use
  `--split dev` for tuning. Reserve `--split holdout` for unseen phrases. Several
  voices reading one prompt count as several recordings of the same example.
- With `--native`, run.py streams canonical mono 16 kHz PCM16 in 100 ms chunks
  through the JNI session and applies the app's adaptive review. Without it,
  run.py parses the transcript if present, otherwise the prompt. Never mix
  parser-only and end-to-end results. Outputs include the first pass, attempted
  alternatives, final transcript, actual and expected fields and mismatches.
  The schedule score excludes the title. The stricter score includes it. Neither
  measures word error rate, microphone behavior or device latency.
- To iterate on review logic alone, save the original results next to the WAVs
  and run them again with `--native` and `--reuse-first`. This trusts the saved
  first pass, then reruns the adaptive decoder and parser. Use this only with
  unchanged WAVs, language, streaming logic and recognizer model. Run an
  independent full decode when any of those change. Keep host compiler options
  consistent across comparisons. The optional native.py flag `--native-cpu`
  enables host-specific optimization and can change close decoding decisions.
- For a private phone replay, pass a ru-2 export ZIP instead of a manifest and
  supply `--native`. The probe uses each attempt's instant, no default time and
  the default waking window. It counts every attempt. Keep the ZIP and result
  files private, even if they only contain text.
- To add a language, supply a generator and independent keys in cases.py, register
  a pinned local voice backend in generate.py, and enable the language explicitly
  in SpeechProbe after the app supports it. Review which model and parser are
  needed before testing. A synthesized control set complements real recordings.
