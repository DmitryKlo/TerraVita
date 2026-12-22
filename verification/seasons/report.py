"""Build an offline viewer from the twelve PNG files created by ClockAudit."""
import base64
import csv
import json
from pathlib import Path
import sys

HERE = Path(__file__).resolve().parent
PARTS = ["Ранняя весна", "Середина весны", "Поздняя весна",
         "Раннее лето", "Середина лета", "Позднее лето",
         "Ранняя осень", "Середина осени", "Поздняя осень",
         "Ранняя зима", "Середина зимы", "Поздняя зима"]


def read_rows(name: str) -> list[dict[str, str]]:
    with (HERE / name).open(encoding="utf-8") as stream:
        return list(csv.DictReader(stream))


def build(shots: Path, output: Path) -> None:
    rows = read_rows("tints-phases.csv")
    control = read_rows("baseline-phases.csv")
    live = read_rows("living-forest-phases.csv")
    for run, expected in ((rows, 0), (control, 12), (live, 0)):
        assert len(run) == 13
        assert sum(int(row["renderer_restart_within_2s"]) for row in run[1:]) == expected
        assert len({row["forest_rgb"] for row in run}) == 12
    phases = []
    for i, (name, row) in enumerate(zip(PARTS, rows[:12], strict=True)):
        path = shots / (row["phase"] + ".png")
        image = path.read_bytes()
        assert image.startswith(b"\x89PNG\r\n\x1a\n") and int(row["client_day"]) == 1 + 8 * i
        phases.append({
            "name": name, "phase": row["phase"], "color": "#" + row["forest_rgb"],
            "image": "data:image/png;base64," + base64.b64encode(image).decode("ascii"),
        })
    template = (HERE / "report.template.html").read_text(encoding="utf-8")
    output.write_text(template.replace("__PHASES__", json.dumps(phases, ensure_ascii=False)), encoding="utf-8")


if __name__ == "__main__":
    build(Path(sys.argv[1]), Path(sys.argv[2]))
