// Generates the team editor's data from a Pokémon Showdown server checkout (built: node build).
// Usage: node tools/gen_editor_data.js <path to pokemon-showdown> app/src/main/assets
//
// Writes:
//   species.tsv  id, name, base stats (hp,atk,def,spa,spd,spe), abilities (|), flags, learnset
//                Species: everything standard in Gen 9 or in the Champions mod.
//                flags: "c" = standard in Champions. Learnset: the union of the Gen 9 and Champions move
//                pools (prevolutions included), as 2-char base-36 indexes into moves.tsv's line order.
//   moves.tsv    rewritten with the 7th column set to the move's display name (other columns unchanged).
//   items.tsv    id, name, flags ("g" = usable in Gen 9, "c" = usable in Champions), and for a Mega Stone
//                the species it Mega Evolves (base species id).
//
// --usage-only writes just usage.tsv (the monthly GitHub Action, .github/workflows/usage.yml).
// node tools/gen_editor_data.js <ps> <assets> --usage [YYYY-MM] also writes usage.tsv from Smogon's monthly
// Showdown usage stats (latest month by default): see writeUsage() below.
'use strict';
const fs = require('fs');
const path = require('path');
const [ps, out] = process.argv.slice(2);
const {Dex} = require(path.resolve(ps, 'dist/sim'));
const g9 = Dex.forGen(9), ch = Dex.mod('champions');
const usageOnly = process.argv.includes('--usage-only');

const moveLines = fs.readFileSync(path.join(out, 'moves.tsv'), 'utf8').trim().split('\n').map(l => l.split('\t'));
const moveIndex = new Map();
moveLines.forEach((f, i) => {
	moveIndex.set(f[0], i);
	while (f.length < 6) f.push('');
	f[6] = Dex.moves.get(f[0]).name || f[0]; // later columns (gen_assets.py: target, flags, multihit) are kept
	while (f.length < 10) f.push('');
	f[10] = (Dex.moves.get(f[0]).shortDesc || Dex.moves.get(f[0]).desc || '').replace(/[\t\n]/g, ' '); // what it does, for the pickers
});
if (!usageOnly) fs.writeFileSync(path.join(out, 'moves.tsv'), moveLines.map(f => f.join('\t')).join('\n') + '\n');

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
	const battleOnly = s.battleOnly && !s.isMega && !s.isPrimal ? 'b' : ''; // Aegislash-Blade: not listed in the species picker
	rows.push([id, s.name, [st.hp, st.atk, st.def, st.spa, st.spd, st.spe].join(','), abil, (ok(c) ? 'c' : '') + battleOnly, learn].join('\t'));
}
if (!usageOnly) fs.writeFileSync(path.join(out, 'species.tsv'), rows.join('\n') + '\n');

const items = [];
for (const it of Dex.items.all()) {
	if (!it.exists) continue;
	const flags = (!g9.items.get(it.id).isNonstandard ? 'g' : '') + (!ch.items.get(it.id).isNonstandard ? 'c' : '');
	const mega = it.megaStone ? Object.keys(it.megaStone).map(k => Dex.toID(k)).join(',') : '';
	items.push([it.id, it.name, flags, mega, (it.shortDesc || it.desc || '').replace(/[\t\n]/g, ' ')].join('\t'));
}
items.sort();
if (!usageOnly) fs.writeFileSync(path.join(out, 'items.tsv'), items.join('\n') + '\n');
console.log(`species ${rows.length}, moves ${moveLines.length}, items ${items.length}`);

if (usageOnly || process.argv.includes('--usage')) writeUsage().catch(e => { console.error(e); process.exit(1); });

/**
 * usage.tsv: the most used sets on Showdown's ladder (Smogon's "chaos" stats, 1500+ rating), one line per
 * Pokémon and format kind:
 *   kind ("c" = Champions VGC, all its Bo1/Bo3 ladders merged; "v" = the latest main-series VGC),
 *   species id (Megas merged into their base species), month,
 *   default set: ability name | item id | nature | spread (6 numbers, /) | 4 move ids (,) | tera type,
 *   items by usage (id:percent, …), moves by usage (id:percent, …),
 *   how many teams in a thousand carry it (all forms and ladders together).
 * The default set is the top of the most used form (a Mega's when the Mega is used more, with its stone);
 * its ability is the base form's most used one, since a Mega's own ability isn't set in the team.
 */
async function writeUsage() {
	const monthArg = process.argv[process.argv.indexOf('--usage') + 1];
	const base = 'https://www.smogon.com/stats/';
	const months = [...(await (await fetch(base)).text()).matchAll(/href="(\d{4}-\d{2})\/"/g)].map(m => m[1]).sort();
	const month = /^\d{4}-\d{2}$/.test(monthArg || '') ? monthArg : months[months.length - 1];
	const list = await (await fetch(`${base}${month}/chaos/`)).text();
	const files = [...list.matchAll(/href="([^"]+-1500\.json)"/g)].map(m => m[1]);
	const champ = files.filter(f => /^gen9championsvgc/.test(f));
	const vgcAll = files.filter(f => /^gen9vgc\d{4}reg[a-z]+(bo3)?-1500/.test(f)).sort();
	const latestReg = vgcAll.length ? vgcAll[vgcAll.length - 1].replace(/(bo3)?-1500\.json$/, '') : null;
	const vgc = vgcAll.filter(f => latestReg && f.startsWith(latestReg));
	const lines = [];
	for (const [kind, fs2, dex] of [['c', champ, ch], ['v', vgc, g9]]) {
		const groups = new Map(); // group id -> [{name, data}]
		const share = new Map(); // group id -> battles-weighted usage
		let battles = 0;
		for (const f of fs2) {
			console.log('usage', month, f);
			const json = await (await fetch(`${base}${month}/chaos/${f}`)).json();
			const data = json.data, nb = json.info['number of battles'] || 0;
			battles += nb;
			for (const [name, e] of Object.entries(data)) {
				const sp = dex.species.get(name);
				if (!sp.exists) continue;
				const g = sp.isMega || sp.isPrimal ? Dex.toID(sp.baseSpecies) : sp.id;
				if (!groups.has(g)) groups.set(g, []);
				groups.get(g).push({sp, e});
				share.set(g, (share.get(g) || 0) + (e.usage || 0) * nb);
			}
		}
		for (const [g, entries] of groups) {
			const total = es => es.reduce((a, x) => a + Object.values(x.e.Abilities).reduce((p, q) => p + q, 0), 0);
			const all = total(entries);
			if (all <= 0) continue;
			const add = (key) => {
				const m = new Map();
				for (const x of entries) for (const [k, v] of Object.entries(x.e[key] || {})) m.set(k, (m.get(k) || 0) + v);
				return [...m.entries()].sort((a, b) => b[1] - a[1]);
			};
			// The most used form (several entries of one form, e.g. Bo1 and Bo3, are summed)
			const byForm = new Map();
			for (const x of entries) {
				if (!byForm.has(x.sp.id)) byForm.set(x.sp.id, []);
				byForm.get(x.sp.id).push(x);
			}
			let top = null, topW = -1;
			for (const [id, es] of byForm) { const w = total(es); if (w > topW) { top = es; topW = w; } }
			const sum = (es, key) => {
				const m = new Map();
				for (const x of es) for (const [k, v] of Object.entries(x.e[key] || {})) m.set(k, (m.get(k) || 0) + v);
				return [...m.entries()].sort((a, b) => b[1] - a[1]);
			};
			const baseForms = entries.filter(x => !x.sp.isMega && !x.sp.isPrimal);
			const abil = sum(baseForms.length ? baseForms : top, 'Abilities');
			const sp0 = dex.species.get(g);
			let ability = abil.length ? dex.abilities.get(abil[0][0]).name : '';
			if (!Object.values(sp0.abilities).includes(ability)) ability = Object.values(sp0.abilities)[0] || '';
			const item = (sum(top, 'Items')[0] || [''])[0];
			const spread = (sum(top, 'Spreads')[0] || ['Serious:0/0/0/0/0/0'])[0].split(':');
			const moves = sum(top, 'Moves').map(m => m[0]).filter(m => m && dex.moves.get(m).exists).slice(0, 4);
			const tera = kind === 'v' ? ((sum(top, 'Tera Types')[0] || [''])[0]) : '';
			const teraName = tera && tera !== 'nothing' ? tera[0].toUpperCase() + tera.slice(1) : '';
			const pct = (arr, n, keep) => arr.filter(([k, v]) => k && keep(k) && v / all >= 0.003).slice(0, n)
				.map(([k, v]) => `${k}:${Math.max(1, Math.round(100 * v / all))}`).join(',');
			const items = pct(add('Items'), 30, k => k !== 'nothing' && dex.items.get(k).exists);
			const mv = pct(add('Moves'), 40, k => dex.moves.get(k).exists);
			const perMille = battles > 0 ? Math.max(1, Math.round(1000 * (share.get(g) || 0) / battles)) : '';
			lines.push([kind, g, month, [ability, item, spread[0], spread[1], moves.join(','), teraName].join('|'), items, mv, perMille].join('\t'));
		}
	}
	lines.sort();
	fs.writeFileSync(path.join(out, 'usage.tsv'), lines.join('\n') + '\n');
	console.log(`usage ${lines.length} lines (${month}; Champions: ${champ.join(' ')}; VGC: ${vgc.join(' ')})`);
}
