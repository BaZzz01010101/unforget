"""Run app parsing or streaming JNI inference on local manifests."""
import argparse
import collections
import concurrent.futures
import json
import os
import subprocess
import tempfile
import zipfile
from pathlib import Path

from cases import ROOT


def summarize(rows):
    counts = collections.defaultdict(collections.Counter)
    for row in rows:
        diff = set(row["differences"])
        counts[row["language"], row["split"], row["family"]].update(
            total=1, schedule=int(not diff - {"title"}), strict=int(not diff))
    print("language split family: schedule / including title / total")
    for group, c in sorted(counts.items()):
        print(*group, c["schedule"], c["strict"], c["total"])


def run(rows, folder, native, jobs, output, reuse_first=False):
    if not rows or jobs < 1:
        raise ValueError("Provide at least one case and one worker")
    java = str(Path(os.environ["JAVA_HOME"]) / "bin/java") if "JAVA_HOME" in os.environ else "java"
    cp = (ROOT / "app/build/speech/classpath.txt").read_text(encoding="utf-8")
    cmd = [java, "-Xmx512m", "-Dfile.encoding=UTF-8", "-cp", cp]
    if native:
        cmd.append(f"-Djava.library.path={native.resolve()}")
    cmd.extend(["io.github.bazzz01010101.unforget.SpeechProbe", str(folder.resolve())])
    if native:
        cmd.append(str(native.resolve()))
        if reuse_first:
            cmd.append("--reuse-first")

    def worker(index):
        part = output.with_suffix(f".{index}.part")
        batch = rows[index::jobs]
        data = "".join(json.dumps(row) + "\n" for row in batch)
        with part.open("wb") as stream:
            subprocess.run(cmd, input=data.encode(), stdout=stream, check=True,
                           cwd=native if native else ROOT)
        results = [json.loads(line) for line in part.read_text(encoding="utf-8").splitlines()]
        if [r["key"] for r in results] != [r["key"] for r in batch]:
            raise RuntimeError(f"Incomplete output: {part}")
        return results

    jobs = min(jobs, len(rows))
    results = [None] * len(rows)
    with concurrent.futures.ThreadPoolExecutor(jobs) as pool:
        for index, batch in enumerate(pool.map(worker, range(jobs))):
            results[index::jobs] = batch
    temp = output.with_suffix(".tmp")
    with temp.open("w", encoding="utf-8") as file:
        for row in results:
            print(json.dumps(row, ensure_ascii=False), file=file)
    temp.replace(output)
    for index in range(jobs):
        output.with_suffix(f".{index}.part").unlink()
    return results


def phone(archive, folder):
    keys = (ROOT / "app/src/main/res/raw/corpus_ru.txt").read_text(encoding="utf-8").splitlines()
    rows = []
    with zipfile.ZipFile(archive) as source:
        report = json.loads(source.read("manifest.json"))
        if report["set"] != "ru-2":
            raise ValueError("Expected an original ru-2 export")
        for i, attempt in enumerate(report["attempts"]):
            number = attempt["number"]
            if not 1 <= number <= len(keys) or keys[number - 1].split("|")[0] != attempt["prompt"]:
                raise ValueError(f"Unknown prompt: {number}")
            audio = f"{i}.wav"
            info = source.getinfo(attempt["audio"])
            if not 46 <= info.file_size <= 1_920_044:
                raise ValueError("Invalid clip size")
            (folder / audio).write_bytes(source.read(info))
            rows.append(dict(language="ru", family="phone", number=number, split="recorded",
                             key=keys[number - 1], at=attempt["at"], audio=audio))
    return rows


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("manifest", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--native", type=Path, help="Directory with JNI library and uncompressed models")
    parser.add_argument("--jobs", type=int, default=1)
    parser.add_argument("--split", choices=["dev", "holdout"])
    parser.add_argument("--reuse-first", action="store_true", help="Recheck saved first passes against the same WAVs")
    args = parser.parse_args()
    if args.reuse_first and (not args.native or args.manifest.suffix.lower() == ".zip"):
        parser.error("--reuse-first requires --native and a JSONL result beside the original WAVs")
    if args.manifest.resolve() == args.output.resolve():
        parser.error("Choose a separate output file")
    if args.manifest.suffix.lower() == ".zip":
        if not args.native or args.split:
            parser.error("Use --native without --split for phone exports")
        with tempfile.TemporaryDirectory() as tmp:
            folder = Path(tmp)
            summarize(run(phone(args.manifest, folder), folder, args.native, args.jobs, args.output))
        return
    with args.manifest.open(encoding="utf-8") as stream:
        rows = [json.loads(line) for line in stream]
    if args.split:
        rows = [row for row in rows if row["split"] == args.split]
    summarize(run(rows, args.manifest.parent, args.native, args.jobs, args.output, args.reuse_first))


if __name__ == "__main__":
    main()
