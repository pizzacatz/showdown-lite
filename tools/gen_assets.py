"""Regenerate app/src/main/assets/{moves,dex}.tsv from Showdown's data JSON.
Usage: python3 tools/gen_assets.py moves.json pokedex.json app/src/main/assets
(download from https://play.pokemonshowdown.com/data/moves.json and pokedex.json)"""
import json, re, sys
def toid(s): return re.sub(r'[^a-z0-9]', '', s.lower())
moves, dex, out = sys.argv[1:4]
m = json.load(open(moves))
with open(f'{out}/moves.tsv', 'w') as f:
    for k, v in sorted(m.items()):
        acc = v.get('accuracy'); acc = '-' if acc is True else acc
        # flags for the damage estimate: c contact, p punch, b bite, u pulse, s slicing, d sound, k always crits, v variable power
        fl = v.get('flags', {})
        flags = ''.join(ch for ch, key in (('c', 'contact'), ('p', 'punch'), ('b', 'bite'), ('u', 'pulse'), ('s', 'slicing'), ('d', 'sound')) if fl.get(key))
        if v.get('willCrit'): flags += 'k'
        if v.get('basePowerCallback'): flags += 'v'
        mh = v.get('multihit'); mh = '' if mh is None else (f"{mh[0]}-{mh[1]}" if isinstance(mh, list) else str(mh))
        f.write(f"{k}\t{v['type']}\t{dict(Physical='P', Special='S', Status='-')[v['category']]}\t{v.get('basePower',0)}\t{acc}\t{v.get('priority',0)}\t{v['name']}\t{v.get('target','normal')}\t{flags}\t{mh}\n")
d = json.load(open(dex))
with open(f'{out}/dex.tsv', 'w') as f:
    for k, v in sorted(d.items()):
        if 'types' not in v: continue
        base = v.get('baseSpecies', v['name']); forme = v.get('forme')
        sid = toid(base) + ('-' + toid(forme) if forme else '')
        f.write(f"{k}\t{'/'.join(v['types'])}\t{sid}\t{v.get('weightkg', 0)}\n")

# items: python3 tools/gen_assets.py moves.json pokedex.json app/src/main/assets items.json
# (items.json = {"id": {"name": ...}}, extracted from https://play.pokemonshowdown.com/data/items.js)
if len(sys.argv) > 4:
    it = json.load(open(sys.argv[4]))
    with open(f'{out}/items.tsv', 'w') as f:
        for k, v in sorted(it.items()):
            f.write(f"{k}\t{v['name']}\n")

# icons.tsv (species id -> index in sprites/pokemonicons-sheet.png) is made like Showdown's
# Dex.getPokemonIconNum: pokedex.json "num" (0 if <0 or >1025), overridden by BattlePokemonIconIndexes
# (the "var BattlePokemonIconIndexes={...};" block in js/battledata.js). Only non-zero entries are written.
