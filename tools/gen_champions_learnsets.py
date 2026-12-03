"""Write app/src/main/assets/champions-learnsets.tsv: each Pokémon's Champions move pool, from the
champions-logic database (its current regulation's legal species and learnsets; Megas use their base
species' pool). Columns: species id, move ids (comma-separated). The team editor uses these for Stat
Points (Champions) teams; other teams keep species.tsv's Gen 9 + Champions pool.
Usage: python3 tools/gen_champions_learnsets.py <champions_logic.db> app/src/main/assets [regulation, default M-D]"""
import re, sqlite3, sys
tid = lambda s: re.sub(r'[^a-z0-9]', '', s.lower())
db, out = sys.argv[1], sys.argv[2]
reg = sys.argv[3] if len(sys.argv) > 3 else 'M-D'
c = sqlite3.connect(f'file:{db}?mode=ro', uri=True)
legal = lambda kind: [r[0] for r in c.execute(
    "select entity_key from format_legality where format_id=? and entity_kind=? and status='legal'", (reg, kind))]
moves = set(tid(m) for m in legal('move'))
pools = {}
for sp in legal('species'):
    pools[tid(sp)] = sorted(tid(r[0]) for r in c.execute('select move_slug from learnset where species_slug=?', (sp,))
                            if tid(r[0]) in moves)
for mega in legal('mega'):
    row = c.execute('select base_slug from mega_evolution where slug=?', (mega,)).fetchone()
    if row and tid(row[0]) in pools: pools[tid(mega)] = pools[tid(row[0])]
with open(f'{out}/champions-learnsets.tsv', 'w') as f:
    for sp in sorted(pools): f.write(f"{sp}\t{','.join(pools[sp])}\n")
print(f'{len(pools)} Pokémon, {reg}, data revision',
      c.execute("select value from meta where key='data_revision'").fetchone()[0])
