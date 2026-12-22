"""Check paired server measurements and assemble the offline tree viewer."""
import argparse
import base64
import csv
import gzip
import io
import json
import math
from collections import defaultdict
from pathlib import Path
from statistics import mean

HERE = Path(__file__).resolve().parent
OAKS = ("oak", "dark_oak", "autumnal_oak")


def content(folder: Path, name: str, archive: str) -> str:
    if folder:
        return (folder / name).read_text(encoding="utf-8")
    raw = (HERE / f"{archive}-{name}.gz").read_bytes()
    return gzip.decompress(raw).decode("utf-8")


def read(folder: Path, version: str) -> tuple[dict, dict]:
    rows = defaultdict(list)
    for r in csv.DictReader(io.StringIO(content(folder, "trees.csv", version))):
        species = r.pop("species")
        record = {k: int(v == "true") if v in ("true", "false") else int(v) for k, v in r.items()}
        record["span"] = (record["dx"] + record["dz"]) / 2
        record["blocks"] = record["wood"] + record["leaves"]
        assert record["sample"] == len(rows[species])
        rows[species].append(record)
    examples = defaultdict(dict)
    for line in content(folder, "shapes.tsv", version).splitlines():
        species, index, wood, leaves = line.split("\t")
        r = rows[species][int(index)]
        example = {k: r[k] for k in ("height", "dx", "dz", "limit", "giant")}
        example["seed"] = str(r["seed"])
        for key, group in (("wood", wood), ("leaves", leaves)):
            xyz = [list(map(int, item.split(","))) for item in group.split()]
            assert len(xyz) == r[key]
            example[key] = xyz
        assert len({tuple(xyz) for xyz in example["wood"] + example["leaves"]}) == r["blocks"]
        examples[species][index] = example
    return rows, examples


def analyze(before: dict, after: dict, births: list[dict]) -> dict:
    totals = {}
    normal = len(after["vanilla_oak"])
    matched = len(before["oak"])
    assert normal >= matched > 0
    for kind, items in after.items():
        reference = kind.startswith("vanilla_")
        regular = items[:normal]
        pairs = regular[:matched]
        assert [r["seed"] for r in before[kind]] == [r["seed"] for r in pairs]
        if not reference:
            assert len(items) == normal + 3 and all(r["giant"] for r in items[normal:])
            assert all(0 < r["blocks"] <= r["limit"] and r["wood"] == r["wood_limit"]
                       and r["connected"] and max(r["dx"], r["dz"]) <= r["profile_width"] for r in items)
            if kind != "dark_oak":
                assert all(r["blocks"] == r["limit"] for r in items)
            if kind in OAKS:
                assert all(6 <= r["dx"] == r["dz"] == r["profile_width"] <= 12
                           and r["basal_logs"] == r["trunk"] ** 2 for r in items)
            else:
                assert mean(r["span"] for r in pairs) < mean(r["span"] for r in before[kind])
        totals[kind] = {
            "old": mean(r["span"] for r in before[kind]),
            "new": mean(r["span"] for r in pairs),
            **{key: mean(r[key] for r in regular) for key in ("span", "height", "wood", "leaves", "blocks")},
        }
    for d in range(6, 13):
        foliage = {k: mean(r["leaves"] for r in after[k][:normal] if r["dx"] == d) for k in OAKS}
        assert foliage["dark_oak"] > max(foliage["oak"], foliage["autumnal_oak"])
    oak = next(r for r in births if r["species"] == "oak")
    n = int(oak["n"])
    counts = [int(oak[f"d{d}"]) for d in range(6, 13)]
    assert sum(counts) == n
    weights = [2 ** (-i / 2) for i in range(7)]
    expected = [v / sum(weights) for v in weights]
    for i, p in enumerate(expected):
        assert abs(counts[i] - p*n) < 5*math.sqrt(n*p*(1-p))
    return {"means": totals, "matched": matched, "normal": normal, "counts": counts,
            "n": n, "giants": int(oak["giants"]), "expected": expected}


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--previous", type=Path)
    parser.add_argument("--current", type=Path)
    parser.add_argument("--archive", action="store_true", help="replace the reviewed samples in this directory")
    parser.add_argument("--screenshots", type=Path, help="directory with the eight unedited GroveAudit PNGs")
    parser.add_argument("--seasons", type=Path, help="directory with the five unedited FoliageAudit PNGs")
    parser.add_argument("--out", type=Path, default=Path("dist/terravita-2.1.1-trees.html"))
    args = parser.parse_args()
    old, former = read(args.previous, "2.0.2")
    current, new = read(args.current, "2.1.1")
    births = (args.current or HERE) / "births.csv"
    report = analyze(old, current, list(csv.DictReader(births.read_text(encoding="utf-8").splitlines())))
    if args.archive:
        assert args.current
        for folder, label in ((args.previous, "2.0.2"), (args.current, "2.1.1")):
            if not folder:
                continue
            for name in ("shapes.tsv", "trees.csv"):
                raw = (folder / name).read_bytes()
                (HERE / f"{label}-{name}.gz").write_bytes(gzip.compress(raw, mtime=0))
        (HERE / "births.csv").write_bytes(births.read_bytes())
        with (HERE / "summary.csv").open("w", encoding="utf-8", newline="") as out:
            writer = csv.writer(out)
            writer.writerow(["species", "paired_previous", "paired_current", "span", "height", "wood", "leaves", "blocks"])
            for species, means in report["means"].items():
                writer.writerow([species, *(round(x, 4) for x in means.values())])
    report.update(old={k: v for k, v in former.items() if not k.startswith("vanilla_")}, new=new)
    report["shore"] = json.loads((HERE / "shore.json").read_text(encoding="utf-8"))
    first, last = report["shore"]
    assert first["wood"] == last["wood"] and first["seed"] == last["seed"]
    assert all(t["dx"] == t["dz"] == 6 and len(t["wood"]) == 31 for t in report["shore"])
    for folder, prefix, labels in (
        (args.seasons, "", ("day-38", "day-62", "day-71", "day-75", "day-11")),
        (args.screenshots, "grove-", ("dark", "oak", "bare", "spring", "young", "autumnal", "conifers", "rare")),
    ):
        if not folder:
            continue
        for label in labels:
            image = (folder / f"{prefix}{label}.png").read_bytes()
            assert image.startswith(b"\x89PNG\r\n\x1a\n")
            report.setdefault("screenshots", {})[label] = "data:image/png;base64," + base64.b64encode(image).decode("ascii")
    template = (HERE / "viewer.html").read_text(encoding="utf-8")
    data = json.dumps(report, ensure_ascii=False, separators=(",", ":")).replace("<", "\\u003c")
    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(template.replace("/*DATA*/", data), encoding="utf-8")
    print("Verified", sum(map(len, current.values())), "trees and", report["n"], "oak profiles")


if __name__ == "__main__":
    main()
