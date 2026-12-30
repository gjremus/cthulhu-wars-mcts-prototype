// One search core. The page starts several and gives each its share of the searches.
Error.stackTraceLimit = 0;   // the engine returns through exceptions; their stack traces cost ~8% of the time
importScripts('main.js');
let game, seats;
onmessage = async e => {
  const m = e.data;
  try {
    if (m.load) {
      Brain.env(m.env);
      const [p, v, k, g] = await Promise.all(['best.policy', 'best.value', 'best.kinds', m.game].map(f => fetch(f).then(r => r.text())));
      const t = performance.now();
      const what = Brain.load(p, v, k);
      game = g; seats = m.seats;
      postMessage({ ready: what, ms: performance.now() - t });
    } else if (m.parity) {
      const out = []; Brain.parity(game, seats, s => out.push(s)); postMessage({ parity: out });
    } else {
      Brain.speed(game, seats, m.sims, m.every, m.offset, (n, i, moves, s) => postMessage({ n, moves, s }));
      postMessage({ done: true, report: Brain.report() });
    }
  } catch (err) { postMessage({ error: String(err) }); }
};
