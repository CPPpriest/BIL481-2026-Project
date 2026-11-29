// Runs acceptance test AT-3 (docs/Acceptance-Tests-and-Criteria.md, Section 4.3) against a running
// StudyLoft server and records the evidence (screenshots, curl output, SQL output) in ./evidence.
//
// Usage (from this folder, with the server running and the database seeded):
//   npm install
//   DATABASE_URL=postgres://user:password@localhost:5432/studyloft BASE_URL=http://localhost:3000 npm run at3
// Optional: CHROME_PATH (default: Google Chrome of macOS, else /usr/bin/google-chrome).
// The script deletes and recreates the accounts atest_buyer_a to atest_buyer_e (Appendix B.1).
'use strict';
const { execSync } = require('child_process');
const fs = require('fs');
const path = require('path');
const puppeteer = require('puppeteer-core');

const BASE = (process.env.BASE_URL || 'http://localhost:3000').replace(/\/$/, '');
const EVID = path.join(__dirname, 'evidence');
if (!process.env.DATABASE_URL) throw new Error('Set DATABASE_URL to the demo database (see the usage above).');
const PSQL = `psql '${process.env.DATABASE_URL}' -P pager=off`;
const MAC_CHROME = '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome';
const CHROME = process.env.CHROME_PATH || (fs.existsSync(MAC_CHROME) ? MAC_CHROME : '/usr/bin/google-chrome');
const PASSWORD = 'AtestPass123';
fs.mkdirSync(EVID, { recursive: true });
const logFile = path.join(EVID, 'at3-run.log');
fs.writeFileSync(logFile, '');
const log = (s = '') => { fs.appendFileSync(logFile, s + '\n'); console.log(s); };
const results = [];
const record = (step, expected, observed, pass, evidence) => {
  results.push({ step, expected, observed, pass, evidence });
  log(`>>> STEP ${step}: ${pass ? 'PASS' : 'FAIL'} - ${observed}`);
};
const sh = (cmd) => execSync(cmd, { encoding: 'utf8', shell: '/bin/bash' });
const sql = (q) => sh(`${PSQL} -c "${q.replace(/"/g, '\\"')}"`);
const sqlLog = (title, q) => { log(`$ psql: ${title}`); const out = sql(q); log(out.trimEnd()); return out; };
const sqlVal = (q) => sh(`${PSQL} -At -c "${q.replace(/"/g, '\\"')}"`).trim();

const tokens = {};
async function api(method, p, body, token) {
  const r = await fetch(BASE + '/api' + p, {
    method, headers: { 'Content-Type': 'application/json', ...(token ? { Authorization: `Bearer ${token}` } : {}) },
    body: body ? JSON.stringify(body) : undefined,
  });
  return { status: r.status, body: await r.json().catch(() => null) };
}
// A curl request as in Appendix B.5; the token is shown shortened in the log.
function curlBuy(user, data, { auth = true } = {}) {
  const h = auth ? `-H 'Authorization: Bearer ${tokens[user]}' ` : '';
  return `curl -s -w ' HTTP %{http_code}\\n' -X POST ${BASE}/api/store/buy ${h}-H 'Content-Type: application/json' --data '${data}'`;
}
function runCurl(cmd) {
  const shown = cmd.replace(/Bearer [^']+/g, (m) => m.slice(0, 20) + '…');
  log(`$ ${shown}`);
  const out = sh(cmd);
  log(out.trimEnd());
  return out;
}
const userId = (u) => sqlVal(`SELECT user_id FROM users WHERE username='${u}'`);
const bal = (u) => sqlVal(`SELECT points||'/'||lifetime_points FROM users WHERE username='${u}'`);
const owned = (u) => sqlVal(`SELECT coalesce(string_agg(i.name, ', ' ORDER BY i.name), '-') FROM inventory v JOIN items i USING (item_id) JOIN users u USING (user_id) WHERE u.username='${u}'`);
const ownedCount = (u) => Number(sqlVal(`SELECT count(*) FROM inventory v JOIN users u USING (user_id) WHERE u.username='${u}'`));

async function openStore(browser, user, shotName) {
  const ctx = await browser.createBrowserContext();
  const page = await ctx.newPage();
  await page.setViewport({ width: 1280, height: 860 });
  await page.goto(BASE + '/', { waitUntil: 'networkidle0' });
  const inputs = await page.$$('form input');
  await inputs[0].type(user);
  await page.type('input[type=password]', PASSWORD);
  await Promise.all([page.waitForSelector('.top-bar'), page.click('button[type=submit]')]);
  await page.evaluate(() => { window.location.hash = '/store'; });
  await page.waitForFunction(() => document.querySelectorAll('.item-card').length === 8);
  if (shotName) await page.screenshot({ path: path.join(EVID, shotName) });
  return { ctx, page };
}
const cards = (page) => page.$$eval('.item-card', (els) => els.map((e) => ({
  name: e.querySelector('h2').textContent, tier: e.querySelector('.muted').textContent,
  cost: e.querySelector('.item-cost').textContent, label: e.querySelector('button').textContent.replace('🔒 ', ''),
})));
const topBar = (page) => page.$$eval('[data-testid=points], [data-testid=tier]', (els) => els.map((e) => e.textContent).join(', '));
const tierBar = (page) => page.$eval('[data-testid=tier-bar]', (e) => e.textContent.replace(/\s+/g, ' ').trim());

(async () => {
  const commit = sh(`git -C '${__dirname}' rev-parse --short HEAD`).trim();
  const browser = await puppeteer.launch({ executablePath: CHROME, headless: true, args: ['--no-sandbox'] });
  log(`AT-3 run ${new Date().toISOString()} | commit ${commit} | ${BASE} | Chrome ${await browser.version()}`);
  log('');
  log('== Preconditions: accounts (B.1), balances (B.2), item ids (B.3)');
  const users = ['atest_buyer_a', 'atest_buyer_b', 'atest_buyer_c', 'atest_buyer_d', 'atest_buyer_e'];
  sql(`DELETE FROM users WHERE username LIKE 'atest\\_buyer\\_%'`);
  for (const u of users) {
    const r = await api('POST', '/auth/register', { username: u, email: `${u}@example.com`, password: PASSWORD });
    log(`POST /api/auth/register ${u} -> ${r.status}`);
  }
  sqlLog('B.2 balances', `UPDATE users SET points = 500, lifetime_points = 500 WHERE username = 'atest_buyer_a';
UPDATE users SET points = 100, lifetime_points = 500 WHERE username = 'atest_buyer_b';
UPDATE users SET points = 950, lifetime_points = 950 WHERE username = 'atest_buyer_c';
UPDATE users SET points = 150, lifetime_points = 150 WHERE username IN ('atest_buyer_d', 'atest_buyer_e');`);
  for (const u of users) {
    tokens[u] = (await api('POST', '/auth/login', { usernameOrEmail: u, password: PASSWORD })).body.token;
  }
  sqlLog('B.3 catalogue', 'SELECT item_id, name, item_type, cost, tier FROM items ORDER BY item_id;');
  sqlLog('B.3 balances before', "SELECT username, points, lifetime_points FROM users WHERE username LIKE 'atest\\_%' ORDER BY username;");
  const ids = Object.fromEntries(sqlVal("SELECT string_agg(name||'='||item_id, ';') FROM items").split(';').map((p) => p.split('=')).map(([n, i]) => [n, Number(i)]));

  try {
    // Step 1
    log('\n== Step 1: A opens the store and uses the filters');
    const A = await openStore(browser, 'atest_buyer_a', 'at3-step1-store-all.png');
    const all = (await cards(A.page)).length;
    await A.page.click('.filters button:nth-child(2)');
    const furn = (await cards(A.page)).length;
    await A.page.screenshot({ path: path.join(EVID, 'at3-step1-filter-furniture.png') });
    await A.page.click('.filters button:nth-child(3)');
    const cloth = (await cards(A.page)).length;
    await A.page.screenshot({ path: path.join(EVID, 'at3-step1-filter-clothing.png') });
    await A.page.click('.filters button:nth-child(1)');
    const tb1 = await topBar(A.page); const tier1 = await tierBar(A.page);
    log(`All=${all}, Furniture=${furn}, Clothing=${cloth}; top bar: ${tb1}; tier bar: ${tier1}`);
    record(1, '8 items; 5 furniture, 3 clothing; 500 pts, Tier 2; 500 / 1000 to Tier 3',
      `${all} items; ${furn} furniture, ${cloth} clothing; top bar "${tb1}"; tier bar "${tier1}"`,
      all === 8 && furn === 5 && cloth === 3 && tb1 === '500 pts, Tier 2' && tier1.includes('500 / 1000 lifetime pts to Tier 3'),
      'at3-step1-*.png');

    // Step 2
    log('\n== Step 2: A checks every item card');
    const before = { 'Floor lamp': 'Buy', Bookshelf: 'Buy', 'Wooden desk': 'Buy', Armchair: 'Buy', 'Grand piano': 'Tier 4 required', Hoodie: 'Buy', Sneakers: 'Buy', 'Winter coat': 'Tier 3 required' };
    const c2 = await cards(A.page);
    c2.forEach((c) => log(`  ${c.name.padEnd(12)} ${c.cost.padEnd(9)} ${c.tier.padEnd(7)} -> ${c.label}  (expected ${before[c.name]})`));
    const ok2 = c2.every((c) => before[c.name] === c.label);
    record(2, 'Cards match the "Before step 3" column', `${c2.filter((c) => before[c.name] === c.label).length}/8 cards as expected`, ok2, 'at3-step1-store-all.png');

    // Step 3
    log('\n== Step 3: A buys the Wooden desk');
    await A.page.click(`[data-testid=item-${ids['Wooden desk']}] button`);
    await A.page.waitForSelector('.notice.success');
    await A.page.waitForFunction(() => document.querySelectorAll('.item-card button').length === 8 && [...document.querySelectorAll('.item-card button')].every((b) => !b.textContent.includes('Buying')));
    const notice = await A.page.$eval('.notice', (e) => e.textContent.replace('×', '').trim());
    await A.page.screenshot({ path: path.join(EVID, 'at3-step3-after-purchase.png') });
    const tb3 = await topBar(A.page);
    const after = { ...before, 'Wooden desk': 'Owned', Armchair: 'Not enough points' };
    const c3 = await cards(A.page);
    c3.forEach((c) => log(`  ${c.name.padEnd(12)} -> ${c.label}  (expected ${after[c.name]})`));
    log(`Notice: "${notice}"; top bar: ${tb3}`);
    sqlLog('B.3 A after purchase', "SELECT username, points, lifetime_points FROM users WHERE username = 'atest_buyer_a';");
    sqlLog('B.3 A inventory', "SELECT u.username, i.name, v.acquired_at FROM inventory v JOIN users u ON u.user_id = v.user_id JOIN items i ON i.item_id = v.item_id WHERE u.username = 'atest_buyer_a';");
    const ok3 = notice.startsWith('Purchased: Wooden desk') && tb3 === '200 pts, Tier 2' && c3.every((c) => after[c.name] === c.label)
      && bal('atest_buyer_a') === '200/500' && owned('atest_buyer_a') === 'Wooden desk' && ownedCount('atest_buyer_a') === 1;
    record(3, 'Success message; 200 pts, Tier 2; cards as "After step 3"; SQL 200/500, one Wooden desk row',
      `"${notice}"; top bar "${tb3}"; ${c3.filter((c) => after[c.name] === c.label).length}/8 cards as expected; SQL ${bal('atest_buyer_a')}, inventory: ${owned('atest_buyer_a')}`,
      ok3, 'at3-step3-after-purchase.png, SQL');
    await A.ctx.close();

    // Step 4
    log('\n== Step 4: direct purchase request for the Wooden desk as A');
    const o4 = runCurl(curlBuy('atest_buyer_a', `{"itemId": ${ids['Wooden desk']}}`));
    record(4, 'Rejected; still 200 points and one Wooden desk row', `${o4.trim()}; SQL ${bal('atest_buyer_a')}, rows ${ownedCount('atest_buyer_a')}`,
      o4.includes('HTTP 409') && o4.includes('ALREADY_OWNED') && bal('atest_buyer_a') === '200/500' && ownedCount('atest_buyer_a') === 1, 'curl, SQL');

    // Step 5
    log('\n== Step 5: B checks the Wooden desk card and sends a direct request');
    const B = await openStore(browser, 'atest_buyer_b', 'at3-step5-buyer-b.png');
    const desk5 = (await cards(B.page)).find((c) => c.name === 'Wooden desk').label;
    await B.ctx.close();
    const o5 = runCurl(curlBuy('atest_buyer_b', `{"itemId": ${ids['Wooden desk']}}`));
    log(`Card: ${desk5}; SQL ${bal('atest_buyer_b')}, owns ${owned('atest_buyer_b')}`);
    record(5, 'Card "Not enough points"; rejected; B 100/500, owns nothing', `card "${desk5}"; ${o5.trim()}; SQL ${bal('atest_buyer_b')}, owns ${owned('atest_buyer_b')}`,
      desk5 === 'Not enough points' && o5.includes('HTTP 409') && o5.includes('NOT_ENOUGH_POINTS') && bal('atest_buyer_b') === '100/500' && ownedCount('atest_buyer_b') === 0, 'at3-step5-buyer-b.png, curl, SQL');

    // Step 6
    log('\n== Step 6: C checks the Winter coat card and sends a direct request');
    const C = await openStore(browser, 'atest_buyer_c', 'at3-step6-buyer-c.png');
    const coat6 = (await cards(C.page)).find((c) => c.name === 'Winter coat').label;
    await C.ctx.close();
    const o6 = runCurl(curlBuy('atest_buyer_c', `{"itemId": ${ids['Winter coat']}}`));
    log(`Card: ${coat6}; SQL ${bal('atest_buyer_c')}, owns ${owned('atest_buyer_c')}`);
    record(6, 'Card "Tier 3 required"; rejected with 403; C 950/950, owns nothing', `card "${coat6}"; ${o6.trim()}; SQL ${bal('atest_buyer_c')}, owns ${owned('atest_buyer_c')}`,
      coat6 === 'Tier 3 required' && o6.includes('HTTP 403') && o6.includes('TIER_LOCKED') && bal('atest_buyer_c') === '950/950' && ownedCount('atest_buyer_c') === 0, 'at3-step6-buyer-c.png, curl, SQL');

    // Step 7
    log('\n== Step 7: two simultaneous purchase requests for the Bookshelf as D');
    const b = ids.Bookshelf;
    const o7 = runCurl(`${curlBuy('atest_buyer_d', `{"itemId": ${b}}`)} & ${curlBuy('atest_buyer_d', `{"itemId": ${b}}`)} & wait`);
    const ok7n = (o7.match(/HTTP 200/g) || []).length;
    sqlLog('B.3 D', "SELECT u.username, u.points, u.lifetime_points, count(v.item_id) AS items FROM users u LEFT JOIN inventory v ON v.user_id = u.user_id WHERE u.username = 'atest_buyer_d' GROUP BY u.user_id;");
    record(7, 'Exactly one succeeds; D 30/150, exactly one Bookshelf row', `${ok7n} of 2 succeeded; SQL ${bal('atest_buyer_d')}, owns ${owned('atest_buyer_d')} (${ownedCount('atest_buyer_d')} row)`,
      ok7n === 1 && bal('atest_buyer_d') === '30/150' && ownedCount('atest_buyer_d') === 1, 'curl, SQL');

    // Step 8
    log('\n== Step 8: Floor lamp and Bookshelf at the same time as E');
    const o8 = runCurl(`${curlBuy('atest_buyer_e', `{"itemId": ${ids['Floor lamp']}}`)} & ${curlBuy('atest_buyer_e', `{"itemId": ${b}}`)} & wait`);
    const ok8n = (o8.match(/HTTP 200/g) || []).length;
    const pts8 = Number(bal('atest_buyer_e').split('/')[0]);
    sqlLog('B.3 E', "SELECT u.username, u.points, u.lifetime_points, count(v.item_id) AS items FROM users u LEFT JOIN inventory v ON v.user_id = u.user_id WHERE u.username = 'atest_buyer_e' GROUP BY u.user_id;");
    record(8, 'Exactly one succeeds; E 70 or 30 points (never < 0), one row', `${ok8n} of 2 succeeded; SQL ${bal('atest_buyer_e')}, owns ${owned('atest_buyer_e')}`,
      ok8n === 1 && (pts8 === 70 || pts8 === 30) && ownedCount('atest_buyer_e') === 1, 'curl, SQL');

    // Step 9
    log('\n== Step 9: invalid item ids as A');
    const o9a = runCurl(curlBuy('atest_buyer_a', '{"itemId": 9999}'));
    const o9b = runCurl(curlBuy('atest_buyer_a', '{"itemId": "1 OR 1=1"}'));
    const items9 = sqlVal('SELECT count(*) FROM items');
    record(9, 'Both rejected; A unchanged (200, one row); items still 8', `9999 -> ${o9a.trim()}; "1 OR 1=1" -> ${o9b.trim()}; SQL A ${bal('atest_buyer_a')}, rows ${ownedCount('atest_buyer_a')}; items ${items9}`,
      o9a.includes('HTTP 404') && o9b.includes('HTTP 400') && bal('atest_buyer_a') === '200/500' && ownedCount('atest_buyer_a') === 1 && items9 === '8', 'curl, SQL');

    // Step 10
    log('\n== Step 10: purchase request for the Hoodie without login');
    const snap = sqlVal("SELECT string_agg(username||':'||points||'/'||lifetime_points, ',' ORDER BY username) FROM users WHERE username LIKE 'atest\\_%'");
    const invSnap = sqlVal('SELECT count(*) FROM inventory');
    const o10 = runCurl(curlBuy(null, `{"itemId": ${ids.Hoodie}}`, { auth: false }));
    const snap2 = sqlVal("SELECT string_agg(username||':'||points||'/'||lifetime_points, ',' ORDER BY username) FROM users WHERE username LIKE 'atest\\_%'");
    record(10, 'Rejected; no test account changes', `${o10.trim()}; accounts ${snap === snap2 ? 'unchanged' : 'CHANGED'}; inventory rows ${invSnap} -> ${sqlVal('SELECT count(*) FROM inventory')}`,
      o10.includes('HTTP 401') && snap === snap2 && invSnap === sqlVal('SELECT count(*) FROM inventory'), 'curl, SQL');
  } finally {
    await browser.close();
  }

  log('\n== Final state (B.3)');
  sqlLog('balances', "SELECT username, points, lifetime_points FROM users WHERE username LIKE 'atest\\_%' ORDER BY username;");
  sqlLog('inventory', "SELECT u.username, i.name, v.acquired_at FROM inventory v JOIN users u ON u.user_id = v.user_id JOIN items i ON i.item_id = v.item_id WHERE u.username LIKE 'atest\\_%' ORDER BY u.username, i.name;");
  log(`\nRESULT: ${results.filter((r) => r.pass).length}/${results.length} steps passed`);
  fs.writeFileSync(path.join(EVID, 'at3-results.json'), JSON.stringify({ commit, date: new Date().toISOString(), results }, null, 2));
})().catch((e) => { log('ERROR ' + e.stack); process.exit(1); });
