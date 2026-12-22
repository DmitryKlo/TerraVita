"""Create an offline comparison from a matching SnowAudit run and five original PNGs."""
import base64
import json
from pathlib import Path
import re
import sys

HERE = Path(__file__).parent
NAMES = {
    'autumn': 'Поздняя осень',
    'winter': 'Ранняя зима',
    'lastSnow': 'Поздняя зима',
    'thaw': 'Ранняя весна',
    'summer': 'Раннее лето',
}


def build(shots: Path, target: Path, log: Path) -> None:
    source = log.read_text(encoding='utf8', errors='replace')
    data = {'phases': [], 'volumes': {}, 'transitions': {}}
    frames = re.findall(r'TV_SNOW frame=(\w+) phase=(\w+) t=(\d+) type=(\w+) strength=([.\d]+)', source)
    assert [frame[0] for frame in frames] == list(NAMES)
    for name, phase, tick, kind, strength in frames:
        raw = (shots / f'{name}.png').read_bytes()
        assert raw.startswith(b'\x89PNG\r\n\x1a\n')
        data['phases'].append(dict(label=NAMES[name], day=int(tick)*256//24000+1, phase=phase,
                                   weather=kind if float(strength) > 0.0 else 'CLEAR',
                                   image='data:image/png;base64,' + base64.b64encode(raw).decode('ascii')))
    for line in source.splitlines():
        if 'TV_SNOW volume=' in line:
            phase = line.split('volume=')[1].split()[0]
            data['volumes'][phase] = {k: int(v) for k, v in re.findall(r'(\w+)=(\d+)', line)}
        elif 'TV_SNOW t=' in line:
            phase = line.split('phase=')[1].split()[0]
            t = int(line.split('TV_SNOW t=')[1].split()[0])
            if phase in ('EARLY_SPRING', 'EARLY_WINTER') and 0 <= t <= 135:
                data['transitions'].setdefault(phase, []).append(
                    [t]+[int(v) for v in re.findall(r'(?:r1|r3|view)=\[(\d+),', line)])
        elif 'TV_SNOW DONE' in line:
            data['result'] = {k: int(v) for k, v in re.findall(r'(\w+)=(\d+)', line)}
    assert data['result']['shots'] == 5 and data['result']['mismatch'] == 0
    assert len(data['volumes']) == 4 and len(data['transitions']) == 2
    assert all(v['ordinary'] == 0 for k, v in data['volumes'].items() if k != 'LATE_WINTER')
    assert data['volumes']['LATE_WINTER']['ordinary'] > 0
    page = (HERE / 'report.template.html').read_text(encoding='utf8')
    target.write_text(page.replace('/* OBSERVATIONS */', json.dumps(data, ensure_ascii=False)), encoding='utf8')


if __name__ == '__main__':
    if len(sys.argv) not in (3, 4):
        raise SystemExit('report.py <screenshots directory> <report.html> [start.log]')
    build(Path(sys.argv[1]), Path(sys.argv[2]), Path(sys.argv[3]) if len(sys.argv) == 4 else HERE / 'observations.txt')
