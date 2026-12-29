"""Generate local 16 kHz PCM fixtures. Never send text or recordings to a service."""
import argparse
import hashlib
import json
import wave
from pathlib import Path
from urllib.request import urlopen

from cases import HOLDOUT, LANGUAGES, challenge, extended

KOKORO = "https://github.com/thewh1teagle/kokoro-onnx/releases/download/model-files-v1.0/"
MODELS = {
    "ru": [("https://models.silero.ai/models/tts/ru/v5_6_ru.pt",
            "04cc9b1d08ce38bcaa9d02c488d80d3e6806d17f7eaa7c95982f36a3cbf50b2e")],
    "en": [(KOKORO + "kokoro-v1.0.onnx", "7d5df8ecf7d4b1878015a32686053fd0eebe2bc377234608764cc0ef3636a6c5"),
           (KOKORO + "voices-v1.0.bin", "bca610b8308e8d99f32e6fe4197e7ec01679264efed0cac9140fe9c29f1fbf7d")],
}
VOICES = {"en": ["af_heart", "bm_george", "am_michael", "bf_emma"],
          "ru": ["baya", "aidar", "kseniya", "eugene"]}


def weights(folder, language, download):
    for url, sha in MODELS[language]:
        path = folder / url.split("/")[-1]
        if download and not path.exists():
            import shutil
            with urlopen(url, timeout=90) as response, path.open("xb") as out:
                shutil.copyfileobj(response, out)
        with path.open("rb") as f:
            if hashlib.file_digest(f, "sha256").hexdigest() != sha:
                raise ValueError(f"Unverified model: {path}")
        yield str(path)


def silero(model, threads):
    import torch
    torch.set_num_threads(threads)
    tts = torch.package.PackageImporter(model).load_pickle("tts_models", "model")

    def speak(text, voice):
        torch.manual_seed(42)
        with torch.no_grad():
            return tts.apply_tts(text=text, speaker=voice, sample_rate=24000).numpy(), 24000
    return speak


def kokoro(model, voices, threads):
    import onnxruntime as rt
    from kokoro_onnx import Kokoro
    opts = rt.SessionOptions()
    opts.intra_op_num_threads = threads
    opts.add_session_config_entry("session.intra_op.allow_spinning", "0")
    session = rt.InferenceSession(model, opts, providers=["CPUExecutionProvider"])
    tts = Kokoro.from_session(session, voices)
    return lambda text, voice: tts.create(text, voice=voice, lang="en-gb" if voice[0] == "b" else "en-us")


SYNTH = {"en": kokoro, "ru": silero}


def save(path, audio, rate):
    import numpy as np
    from scipy.signal import resample_poly
    samples = resample_poly(audio, 16000, rate)
    if samples.ndim != 1 or not 3200 <= len(samples) <= 950000 or not np.isfinite(samples).all():
        raise ValueError(f"Invalid audio for {path}")
    if np.max(np.abs(samples)) < .001:
        raise ValueError(f"Silent clip: {path}")
    pcm = np.pad(np.rint(samples.clip(-1, 1) * 32767).astype("<i2"), (1600, 4800))
    temp = path.with_suffix(".part")
    with wave.open(str(temp), "wb") as stream:
        stream.setparams((1, 2, 16000, 0, "NONE", ""))
        stream.writeframes(pcm.tobytes())
    temp.replace(path)


def prompts(language, extra=False, blind=False):
    seen = set()
    source = challenge(language) if blind else extended(language) if extra else LANGUAGES[language]()
    for family, key in source:
        fields = key.split("|")
        if len(fields) not in (6, 7):
            raise ValueError(f"Bad answer key: {key}")
        text = fields[0]
        if not text or text in seen:
            raise ValueError(f"Duplicate or empty prompt: {text}")
        seen.add(text)
        split = "holdout" if extra or blind or family in HOLDOUT[language] else "dev"
        yield dict(language=language, family=family, split=split, key=key, at="2026-01-05T06:00:00Z")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("language", choices=LANGUAGES)
    parser.add_argument("out", type=Path)
    parser.add_argument("--models", type=Path)
    parser.add_argument("--download", action="store_true", help="Fetch missing pinned TTS weights")
    parser.add_argument("--voices", nargs="+")
    parser.add_argument("--threads", type=int, default=3)
    parser.add_argument("--limit", type=int)
    suite = parser.add_mutually_exclusive_group()
    suite.add_argument("--challenge", action="store_true", help="Separate contrast pairs for unseen voices")
    suite.add_argument("--extra", action="store_true", help="Additional calendar and control cases")
    args = parser.parse_args()
    lang = args.language
    args.out.mkdir(parents=True, exist_ok=True)
    rows = list(prompts(lang, args.extra, args.challenge))[:args.limit]
    if args.models:
        args.models.mkdir(parents=True, exist_ok=True)
        speak = SYNTH[lang](*weights(args.models, lang, args.download), threads=args.threads)
        voices = args.voices or VOICES[lang]
    else:
        voices = ["text"]
    for voice in voices:
        if not voice.replace("_", "").isalnum():
            raise ValueError(voice)
        suffix = "-challenge" if args.challenge else "-extra" if args.extra else ""
        manifest = args.out / f"{lang}-{voice}{suffix}.jsonl"
        with manifest.with_suffix(".tmp").open("w", encoding="utf-8") as file:
            for index, row in enumerate(rows):
                item = dict(row, voice=voice)
                if args.models:
                    text = row["key"].split("|")[0]
                    digest = hashlib.sha256(f"v1 {MODELS[lang]} {voice} {text}".encode()).hexdigest()
                    clip = args.out / f"{digest}.wav"
                    if not clip.exists():
                        save(clip, *speak(text, voice))
                    item["audio"] = clip.name
                print(json.dumps(item, ensure_ascii=False), file=file)
                if index % 100 == 0:
                    print(voice, index, flush=True)
        manifest.with_suffix(".tmp").replace(manifest)
        print(manifest, len(rows), flush=True)


if __name__ == "__main__":
    main()
