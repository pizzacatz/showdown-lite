// Writes app/src/main/assets/champions-moves.tsv: the moves Pokémon Champions changes from Gen 9
// (Showdown's data/mods/champions). Columns: id, type, category (P/S/-), base power, accuracy ("-" = never
// misses), target. The app uses these in place of moves.tsv's values in Champions battles.
// Usage: node tools/gen_champions_moves.js <path to a built pokemon-showdown> app/src/main/assets
const path = require('path'), fs = require('fs');
const [ps, out] = process.argv.slice(2);
const {Dex} = require(path.resolve(ps, 'dist/sim'));
const C = Dex.mod('champions'), keys = ['basePower', 'accuracy', 'type', 'category', 'target'];
const lines = [];
for (const m of C.moves.all()) {
  if (m.isNonstandard) continue;
  const b = Dex.moves.get(m.id);
  if (!b.exists || keys.every(k => m[k] === b[k])) continue;
  lines.push([m.id, m.type, {Physical: 'P', Special: 'S', Status: '-'}[m.category], m.basePower,
    m.accuracy === true ? '-' : m.accuracy, m.target].join('\t'));
}
lines.sort();
fs.writeFileSync(path.join(out, 'champions-moves.tsv'), lines.join('\n') + '\n');
console.log(`${lines.length} Champions move changes`);
