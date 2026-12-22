"""Rebuild TerraVita models, drop tables and item translations using the project root."""
from pathlib import Path
import json

ROOT = Path('src/main/resources')
ASSETS = ROOT / 'assets/terravita'
TREES = {
    'oak': 'дуба', 'birch': 'берёзы', 'spruce': 'ели', 'acacia': 'акации',
    'dark_oak': 'тёмного дуба', 'jungle': 'тропического дерева', 'cherry': 'вишни',
    'mangrove': 'мангрового дерева', 'azalea': 'азалии', 'autumnal_oak': 'осеннего дуба',
    'yellow_birch': 'жёлтой берёзы', 'pale_cherry': 'бледной вишни', 'walnut': 'ореха',
    'cypress': 'кипариса', 'willow': 'ивы', 'alder': 'ольхи', 'cedar': 'кедра',
    'maple': 'клёна', 'red_maple': 'красного клёна',
}
NML = {'autumnal_oak', 'yellow_birch', 'pale_cherry', 'walnut', 'cedar', 'maple', 'red_maple'}
EN = {'itemGroup.terravita.forest': 'TerraVita · Living Forest',
      'block.terravita.leaf_litter': 'Leaf Litter'}
RU = {'itemGroup.terravita.forest': 'TerraVita · Живой лес',
      'block.terravita.leaf_litter': 'Листовой опад'}

def write(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, ensure_ascii=False, indent=2)+'\n', encoding='utf-8')

def item(name, sprite, dependency=None):
    write(ASSETS / f'models/item/{name}.json',
          {'parent': 'minecraft:item/generated', 'textures': {'layer0': f'terravita:block/{sprite}'}})
    loot = {'type': 'minecraft:block', 'pools': [{'rolls': 1,
            'conditions': [{'condition': 'minecraft:survives_explosion'}],
            'entries': [{'type': 'minecraft:item', 'name': f'terravita:{name}'}]}]}
    if dependency:
        loot['neoforge:conditions'] = [{'type': 'neoforge:mod_loaded', 'modid': dependency}]
    write(ROOT / f'data/terravita/loot_table/blocks/{name}.json', loot)

for tree, russian in TREES.items():
    name = f'{tree}_sapling'
    RU[f'block.terravita.{name}'] = 'Живой саженец ' + russian
    EN[f'block.terravita.{name}'] = 'Living ' + tree.replace('_',' ').title() + ' Sapling'
    model = f'terravita:block/{name}'
    write(ASSETS / f'blockstates/{name}.json', {'variants': {'': {'model': model}}})
    write(ASSETS / f'models/block/{name}.json',
          {'parent': 'minecraft:block/cross', 'render_type': 'minecraft:cutout', 'textures': {'cross': model}})
    item(name, name, 'nomansland' if tree in NML else 'goodending' if tree == 'cypress' else None)

write(ASSETS/'lang/en_us.json',EN)
write(ASSETS/'lang/ru_ru.json',RU)
variants = {}
for age in range(3):
    name = f'leaf_litter_{age}'
    texture = f'terravita:block/{name}'
    variants[f'age={age}'] = [{'model': texture,'y': angle} for angle in (0,90,180,270)]
    def plane(x1,z1,x2,z2,y,rotation):
        return {'from': [x1,y,z1], 'to': [x2,y,z2],
                'faces': {side: {'texture': '#pile', 'rotation': rotation} for side in ('up','down')}}
    elements = [plane(0,0,16,16,.34,0)]
    if age == 0:
        elements.append(plane(3,5,11,13,.78,90))
    write(ASSETS / f'models/block/{name}.json',
          {'parent': 'minecraft:block/block', 'render_type': 'minecraft:cutout',
           'textures': {'particle': texture, 'pile': texture},
           'elements': elements})
write(ASSETS/'blockstates/leaf_litter.json',{'variants':variants})
item('leaf_litter','leaf_litter_0')
