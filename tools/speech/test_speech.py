"""Small offline checks for the benchmark itself. No speech models required."""
import json
import tempfile
import unittest
import wave
import zipfile
from pathlib import Path

import generate
import run


class SpeechTest(unittest.TestCase):
    def test_suites_have_independent_prompts(self):
        for language in generate.LANGUAGES:
            seen = set()
            for args in ({}, {"extra": True}, {"blind": True}):
                batch = list(generate.prompts(language, **args))
                self.assertTrue(batch)
                for row in batch:
                    phrase = row["key"].split("|")[0].casefold()
                    self.assertFalse(phrase in seen, phrase)
                    seen.add(phrase)
                    if args:
                        self.assertEqual(row["split"], "holdout")

    def test_reject_unverified_model(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp)
            name = generate.MODELS["en"][0][0].split("/")[-1]
            (path / name).write_bytes(b"partial")
            with self.assertRaises(ValueError):
                list(generate.weights(path, "en", False))

    def test_wave_format_and_phone_import(self):
        import numpy as np
        with tempfile.TemporaryDirectory() as tmp:
            folder = Path(tmp)
            clip = folder / "test.wav"
            audio = np.sin(np.arange(24000) * 0.1) / 2
            generate.save(clip, audio, 24000)
            with wave.open(str(clip)) as f:
                self.assertEqual((1, 2, 16000), f.getparams()[:3])
                self.assertGreaterEqual(f.getnframes(), 16000)
            with self.assertRaises(ValueError):
                generate.save(clip, audio * 0, 24000)

            row = next(generate.prompts("ru"))
            attempt = dict(number=1, prompt=row["key"].split("|")[0], at=row["at"], audio="nested/test.wav")
            archive = folder / "recordings.zip"
            with zipfile.ZipFile(archive, "w") as out:
                out.write(clip, attempt["audio"])
                out.writestr("manifest.json", json.dumps(dict(set="ru-2", attempts=[attempt, attempt])))
            rows = run.phone(archive, folder)
            self.assertEqual(2, len(rows))
            self.assertNotEqual(rows[0]["audio"], rows[1]["audio"])
            for imported in rows:
                self.assertEqual(row["key"], imported["key"])
                self.assertEqual(clip.read_bytes(), (folder / imported["audio"]).read_bytes())
            self.assertFalse((folder / "nested").exists())


if __name__ == "__main__":
    unittest.main()
