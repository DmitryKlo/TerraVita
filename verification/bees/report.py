"""Build the offline Russian report from the observations. Python 3, no dependencies."""
from collections import defaultdict
import csv
import json
from pathlib import Path
import sys

base = Path(__file__).resolve().parent
out = Path(sys.argv[1]) if len(sys.argv) > 1 else base / "report.html"
series = defaultdict(lambda: defaultdict(lambda: [0, 0.0, 0]))
outcomes = defaultdict(lambda: [0, 0, 0, 0])
with (base / "colonies.csv").open(encoding="utf-8") as f:
    for r in csv.DictReader(f):
        t = int(r["tick"])
        kind = "normal" if r["speed"] == "1" else r["initial_weather"]
        site, profile = r["site"], r["profile"]
        value = series[".".join((kind, site, profile))][t]
        workers = int(r["in"]) + int(r["out"])
        value[0] += workers
        value[1] += float(r["stores"])
        value[2] += 1
        if t == (2304000 if kind == "normal" else 36000):
            row = outcomes[".".join((kind, site))]
            i = 0 if profile == "control" else 2
            row[i] += int(workers > 0)
            row[i + 1] += 1

data = {}
for key, values in series.items():
    last = max(values)
    data[key] = [[round(t/last, 6), round(workers/n, 3), round(stores/n, 3)]
                 for t, (workers, stores, n) in sorted(values.items())]
assert len(data) == 3 * 9 * 2
assert len(outcomes) == 27
assert [sum(r[j] for k, r in outcomes.items() if not k.startswith("normal")
            and not k.endswith((".bare", ".two"))) for j in range(4)] == [20, 42, 40, 42]
with (base / "forest.csv").open(encoding="utf-8") as f:
    forest = [r for r in csv.DictReader(f) if int(r["quarter"]) > 0]
assert [sum(int(r["occupied"]) > 0 for r in forest if r["profile"] == v)
        for v in ("control", "selected")] == [20, 32]
html = (base / "report.template.html").read_text(encoding="utf-8")
html = html.replace("/*TIME_SERIES*/", json.dumps(data, separators=(",", ":")))
html = html.replace("/*SURVIVORS*/", json.dumps(outcomes, separators=(",", ":")))
out.parent.mkdir(exist_ok=True, parents=True)
out.write_text(html, encoding="utf-8")
print(out, out.stat().st_size)
