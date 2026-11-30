// Generates the team editor's data from a Pokémon Showdown server checkout (built: node build).
// Usage: node tools/gen_editor_data.js <path to pokemon-showdown> app/src/main/assets
//
// Writes:
//   species.tsv  id, name, base stats (hp,atk,def,spa,spd,spe), abilities (|), flags, learnset
//                Species: everything standard in Gen 9 or in the Champions mod.
//                flags: "c" = standard in Champions. Learnset: the union of the Gen 9 and Champions move
//                pools (prevolutions included), as 2-char base-36 indexes into moves.tsv's line order.
//   moves.tsv    rewritten with a 7th column: the move's display name (existing columns unchanged).
//   items.tsv    id, name, flags: "g" = usable in Gen 9, "c" = usable in Champions.
'use strict';
const fs = require('fs');
const path = require('path');
const [ps, out] = process.argv.slice(2);
const {Dex} = require(path.resolve(ps, 'dist/sim'));
const g9 = Dex.forGen(9), ch = Dex.mod('champions');

const moveLines = fs.readFileSync(path.join(out, 'moves.tsv'), 'utf8').trim().split('\n').map(l => l.split('\t'));
const moveIndex = new Map();
moveLines.forEach((f, i) => {
	moveIndex.set(f[0], i);
	f.length = 6;
	f.push(Dex.moves.get(f[0]).name || f[0]);
});
fs.writeFileSync(path.join(out, 'moves.tsv'), moveLines.map(f => f.join('\t')).join('\n') + '\n');

const ok = s => s.exists && s.num > 0 && !s.isNonstandard;
const ids = new Set();
for (const s of g9.species.all()) if (ok(s)) ids.add(s.id);
for (const s of ch.species.all()) if (ok(s)) ids.add(s.id);
const rows = [];
for (const id of [...ids].sort()) {
	const a = g9.species.get(id), c = ch.species.get(id);
	const s = ok(c) ? c : a;
	const pool = new Set();
	for (const dex of [g9, ch]) {
		try { for (const m of dex.species.getMovePool(id)) pool.add(m); } catch (e) {}
	}
	const learn = [...pool].map(m => moveIndex.get(m)).filter(i => i !== undefined).sort((x, y) => x - y)
		.map(i => i.toString(36).padStart(2, '0')).join('');
	const st = s.baseStats;
	const abil = Object.values(s.abilities).filter(Boolean).join('|');
	rows.push([id, s.name, [st.hp, st.atk, st.def, st.spa, st.spd, st.spe].join(','), abil, ok(c) ? 'c' : '', learn].join('\t'));
}
fs.writeFileSync(path.join(out, 'species.tsv'), rows.join('\n') + '\n');

const items = [];
for (const it of Dex.items.all()) {
	if (!it.exists) continue;
	const flags = (!g9.items.get(it.id).isNonstandard ? 'g' : '') + (!ch.items.get(it.id).isNonstandard ? 'c' : '');
	items.push([it.id, it.name, flags].join('\t'));
}
items.sort();
fs.writeFileSync(path.join(out, 'items.tsv'), items.join('\n') + '\n');
console.log(`species ${rows.length}, moves ${moveLines.length}, items ${items.length}`);
