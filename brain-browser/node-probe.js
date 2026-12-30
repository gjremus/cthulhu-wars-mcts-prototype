// node node-probe.js <main.js> <ckptDir> <game.txt> <seats> parity | speed <sims> <every> <offset>
Error.stackTraceLimit = 0;
const fs = require('fs'), path = require('path');
const { Brain } = (() => { const src = fs.readFileSync(process.argv[2], 'utf8'); return new Function(src + '\nreturn { Brain };')(); })();
const [ , , , ck, game, seats, mode, ...rest] = process.argv;
Brain.env({ CW_FOCUS: 'TT', CW_TT_TRIBE: 'Leng', CW_PLAYERS: '4', CW_KIND_SLOTS: '256', CW_EFFECTS: '1', CW_QNORM: '1' });
const read = f => fs.readFileSync(f, 'utf8');
Brain.load(read(path.join(ck, 'best.policy')), read(path.join(ck, 'best.value')), read(path.join(ck, 'best.kinds')));
const text = read(game);
if (mode === 'parity') Brain.parity(text, seats, s => process.stdout.write(s + '\n'));
else {
  let t = 0, k = 0;
  Brain.speed(text, seats, +rest[0], +rest[1], +rest[2], (n, i, c, s) => { t += s; k++; process.stdout.write(`${n} ${i} ${c} ${s.toFixed(3)}\n`); });
  console.log(`MEAN ${(t / k).toFixed(3)} s over ${k} decisions; ${Brain.report()}`);
}
