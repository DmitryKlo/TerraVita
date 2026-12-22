"""Combine nine-site server recordings. Pass the directory containing the named test runs."""
import csv
from pathlib import Path
import sys

root=Path(sys.argv[1])
output=Path(__file__).with_name("colonies.csv")
data=[]
for tag,role in [('Base','control'),('Final','selected'),('NormalBase','control'),('NormalFinal','selected')]:
    normal=tag.startswith('Normal')
    for run in ('A' if normal else 'ABCDEF'):
        name='api'+tag+('' if tag=='NormalFinal' else run)
        with (root/name/'apiary.csv').open(encoding='utf-8') as f:
            rows=list(csv.DictReader(f))
        assert int(rows[-1]['tick'])==(2304000 if normal else 36000)
        assert len({r['site'] for r in rows})==9
        for r in rows:
            data.append(dict(profile=role,speed=1 if normal else 256,run=run,
                             initial_weather='clear' if run<'E' else 'rain',**r))
with output.open('w',encoding='utf-8',newline='') as out:
    w=csv.DictWriter(out,list(data[0]),lineterminator='\n')
    w.writeheader()
    w.writerows(data)
print(len(data),'measurements')
