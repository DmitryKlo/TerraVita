"""Check paired shoots and assemble the local, offline 2.1.2 trial report."""
import argparse
import base64
import csv
import gzip
import json
import re
from pathlib import Path

HERE = Path(__file__).resolve().parent
TICKS = (20, 110, 220, 440, 880, 1510)


def shoots(path: Path, check: bool) -> dict:
    plants, bare = set(), set()
    steps = peak = first = 0
    with path.open(encoding="utf-8") as src:
        for row in csv.DictReader(src):
            key = (row["species"], row["seed"])
            plants.add(key)
            steps += 1
            if int(row["leaves"]) == 0:
                bare.add(key)
            if row["step"] == "0":
                first = max(first, int(row["leaves"]))
                if check:
                    assert int(row["wood"]) == 1
            peak = max(peak, int(row["added"]))
    if check:
        assert not bare and peak <= 6 and first <= 5
    return dict(keys=plants, bare=len(bare), steps=steps, peak=peak, first=first)


def timeline(folder: Path) -> dict:
    rows = {}
    start, gap, peak = 1600, 1600, 0
    with (folder / "sprouts.csv").open(encoding="utf-8") as src:
        for row in csv.DictReader(src):
            items = rows.setdefault(row["species"], [])
            t, height, wood, leaves, added = (int(row[k]) for k in ("elapsed", "height", "wood", "leaves", "added"))
            assert not wood or leaves > 0
            if not items or items[-1][1:] != [height, wood, leaves]:
                if items:
                    assert 0 <= wood - items[-1][2] <= 1
                    if len(items) > 1:
                        gap = min(gap, t - items[-1][0])
                    start, peak = min(start, t), max(peak, added)
                items.append([t, height, wood, leaves])
    log = (folder / "start.log").read_text(errors="replace")
    assert "SPROUT_PASS ticks=1600" in log and "SPROUT_FAIL" not in log
    assert len(rows) == 8 and start >= 60 and gap >= 40 and peak <= 6
    return dict(trees=rows, start=start, gap=gap, peak=peak)


def seasons(folder: Path) -> dict:
    data = {}
    log = (folder / "start.log").read_text(errors="replace")
    assert re.search(r"TV_SYNC DONE checks=\d+ unmatched=0 phases=12", log)
    for line in log.splitlines():
        found = re.search(r"TV_(?:SNOW volume|SURFACE phase)=(\w+)\+280 (.*)", line)
        if not found:
            continue
        sample = {k: int(v) for k, v in re.findall(r"(\w+)=(\d+)", found[2])}
        data.setdefault(found[1], {}).update(sample)
    assert len(data) == 12
    for phase, sample in data.items():
        if not phase.endswith("WINTER"):
            assert not any(sample[k] for k in ("ordinary", "ice", "snowlogged")), (phase, sample)
    assert data["LATE_WINTER"]["chunks"] == data["EARLY_SPRING"]["chunks"] == 441
    return data


def png(folder: Path, name: str) -> str:
    raw = (folder / "screenshots" / (name + ".png")).read_bytes()
    assert raw.startswith(b"\x89PNG\r\n\x1a\n")
    return "data:image/png;base64," + base64.b64encode(raw).decode("ascii")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    for flag in ("old", "bench", "grove", "year"):
        parser.add_argument("--" + flag, type=Path, required=True)
    parser.add_argument("--archive", action="store_true")
    parser.add_argument("--out", type=Path, default=Path("dist/terravita-2.1.2-growth.html"))
    args = parser.parse_args()
    old = shoots(args.old / "juveniles.csv", False)
    new = shoots(args.bench / "juveniles.csv", True)
    assert old["keys"] <= new["keys"]
    for trial in (old, new):
        trial["count"] = len(trial.pop("keys"))
    data = dict(old=old, new=new, year=seasons(args.year), **timeline(args.grove))
    if args.archive:
        for folder, name, version in ((args.old, "juveniles", "2.1.1"), (args.bench, "juveniles", "2.1.2"),
                                      (args.grove, "sprouts", "2.1.2")):
            raw = (folder / f"{name}.csv").read_bytes()
            (HERE / f"{version}-{name}.csv.gz").write_bytes(gzip.compress(raw, mtime=0))
        (HERE / "2.1.2-observations.json").write_text(json.dumps(data, indent=2) + "\n", encoding="utf-8")
    data["growth"] = {str(t): png(args.grove, f"sprouts-{t}") for t in TICKS}
    data["weather"] = {s: png(args.year, s) for s in ("LATE_WINTER", "EARLY_SPRING")}
    html = (HERE / "thaw.html").read_text(encoding="utf-8")
    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(html.replace("/*RESULTS*/", json.dumps(data).replace("<", "\\u003c")), encoding="utf-8")
    print(args.out, old, new, data["start"], data["gap"], data["peak"])


if __name__ == "__main__":
    main()
