// node browser-test.js <dir with best.* and okN.txt/okN.seat> <main.js> <parity | "cores:sims,..."> <games> [every]
const http = require('http'), fs = require('fs'), path = require('path');
const { chromium } = require(process.env.PLAYWRIGHT || 'playwright');
const [ , , data, main, what, games, every] = process.argv;
const find = u => u === '/main.js' ? main : [path.join(__dirname, 'page', path.basename(u)), path.join(data, path.basename(u))].find(f => fs.existsSync(f));
const srv = http.createServer((q, r) => { const u = q.url.split('?')[0], f = find(u); if (!f) { r.writeHead(404); return r.end(); }
  r.writeHead(200, { 'Content-Type': f.endsWith('.js') ? 'text/javascript' : f.endsWith('.html') ? 'text/html' : 'text/plain' }); fs.createReadStream(f).pipe(r); });
srv.listen(0, '127.0.0.1', async () => {
  const b = await chromium.launch(); console.log('Chromium', b.version());
  const run = async args => { const p = await b.newPage(); await p.goto(`http://127.0.0.1:${srv.address().port}/index.html?${args}`);
    await p.waitForFunction(() => window.result, null, { timeout: 0 }); const r = await p.evaluate(() => window.result); await p.close(); return r; };
  for (const c of what.split(',')) { let all = [];
    for (const g of games.split(',')) {
      const base = `game=ok${g}.txt&seats=${fs.readFileSync(path.join(data, `ok${g}.seat`), 'utf8').trim()}`;
      if (c === 'parity') { const r = await run(base + '&parity=1'); if (r.error) console.log(r); else fs.writeFileSync(path.join(data, `okweb${g}`), r.parity.join('\n') + '\n'); continue; }
      const [cores, sims] = c.split(':'); const r = await run(`${base}&cores=${cores}&sims=${sims}&every=${every || 16}`);
      if (r.error) { console.log(r); continue; } all = all.concat(r.times); if (c === what.split(',')[0]) console.log('brain ready after', Math.round(r.loadMs), 'ms'); }
    if (all.length) { all.sort((x, y) => x - y); console.log(c, 'n', all.length, 'mean', (all.reduce((x, y) => x + y, 0) / all.length).toFixed(2), 'median', all[all.length >> 1].toFixed(2), 'max', all[all.length - 1].toFixed(2)); }
  }
  await b.close(); srv.close();
});
