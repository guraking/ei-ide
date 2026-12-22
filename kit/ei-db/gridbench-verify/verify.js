// AG Grid 작업대 예제를 실제 AG Grid 에 JSP · React · Vue 로 붙여 「확인」 영역을 돌리고 그림(PNG)을 찍는다. 쓰는 법은 README.md.
const fs = require('fs');
const path = require('path');
const { createRequire } = require('module');
const { chromium } = require('playwright');

const [dump, modules, ...options] = process.argv.slice(2);
if (!dump || !modules) throw new Error('쓰는 법: node verify.js <GridCheck 가 쓴 폴더> <npm 폴더> [--shot] [--only 글] [--from 번호] [--targets html,jsx,vue]');
const load = createRequire(path.join(path.resolve(modules), 'package.json'));
const esbuild = load('esbuild');
const sfc = load('@vue/compiler-sfc');
const option = name => options.includes(name) ? options[options.indexOf(name) + 1] : '';
const SHOT = options.includes('--shot');
const ONLY = option('--only');
const FROM = Number(option('--from') || 1);
const TARGETS = (option('--targets') || 'html,jsx,vue').split(',');
const IMAGES = path.join(__dirname, '../resources/ei/db/grid/img');
const ORIGIN = 'http://localhost/';   // 실제로 접속하지 않는다. 아래 route 가 답한다
const WIDTH = 720;
const MARGIN = 12;
const MAX_GRID_HEIGHT = 330;
const SCALE = 2;   // GridBenchDialog 의 SHOT_SCALE 과 같다
const PAGES = 8;
const TYPES = { html: 'text/html', js: 'text/javascript' };
const STYLE = `@font-face{font-family:Shot;src:url(${ORIGIN}font);font-weight:45 920}
html{font:14px/1.5 Shot,sans-serif;color:#1f2937;background:#fff;--ag-font-family:Shot}body{margin:${MARGIN}px}
button,input{font:inherit;margin:0 4px 8px 0;padding:2px 10px}`;

const file = name => fs.readFileSync(path.join(dump, name), 'utf8');
const dist = name => fs.readFileSync(path.join(modules, 'node_modules', name));

/** React · Vue 와 그리드를 한 파일로 묶는다. 그리드 컴포넌트는 api 를 window.__api 로 알려 주게 감싼다. */
async function vendor() {
  const names = ['react', 'react/jsx-runtime', 'react-dom/client', 'vue', 'ag-grid-community', 'ag-grid-enterprise', 'ag-grid-react', 'ag-grid-vue3'];
  const entry = names.map((n, i) => `import * as m${i} from ${JSON.stringify(n)};`).join('\n')
    + `\nconst mods = {${names.map((n, i) => `${JSON.stringify(n)}: m${i}`).join(',')}};
const ready = own => e => { window.__api = e.api; if (own) own(e); };
mods['ag-grid-react'] = { ...m6, AgGridReact: p => m0.createElement(m6.AgGridReact, { ...p, onGridReady: ready(p.gridOptions && p.gridOptions.onGridReady) }) };
mods['ag-grid-vue3'] = { ...m7, AgGridVue: Object.assign((p, c) => m3.h(m7.AgGridVue, { ...c.attrs, onGridReady: ready(c.attrs.onGridReady || (c.attrs.gridOptions && c.attrs.gridOptions.onGridReady)) }), { inheritAttrs: false }) };
window.require = n => { if (!mods[n]) throw new Error('모르는 import: ' + n); return mods[n]; };`;
  const out = await esbuild.build({ stdin: { contents: entry, resolveDir: path.resolve(modules) }, bundle: true, write: false, minify: true,
    format: 'iife', define: { 'process.env.NODE_ENV': '"development"', __VUE_OPTIONS_API__: 'true', __VUE_PROD_DEVTOOLS__: 'false', __VUE_PROD_HYDRATION_MISMATCH_DETAILS__: 'false' } });
  return out.outputFiles[0].text;
}

function pageFor(target, id) {
  const head = `<!DOCTYPE html><html lang="ko"><head><meta charset="utf-8"><style>${STYLE}</style>`;
  if (target === 'html') return `${head}</head><body>${file(id + '.html')}</body></html>`;
  let code = file(`${id}.${target}`);
  let css = file(id + '.css');
  let mount = `require('react-dom/client').createRoot(document.getElementById('app')).render(require('react').createElement(module.exports.default));`;
  if (target === 'vue') {
    const { descriptor, errors } = sfc.parse(code);
    if (errors.length) throw errors[0];
    code = sfc.compileScript(descriptor, { id: 'a', inlineTemplate: true }).content;
    css = descriptor.styles.map(s => s.content).join('\n');
    mount = `require('vue').createApp(module.exports.default).mount('#app');`;
  }
  const js = esbuild.transformSync(code, { loader: 'jsx', jsx: 'automatic', format: 'cjs' }).code;
  return `${head}<style>${css}</style><script src="/vendor.js"></script></head><body><div id="app"></div>
<script>(() => { const module = { exports: {} }; const exports = module.exports; ${js.replace(/<\/script/g, '<\\/script')}\n${mount} })();</script></body></html>`;
}

/** 「확인」 영역이 쓰는 함수. row 는 화면 줄 번호(0부터), col 은 colId. */
function helpers(page, seen) {
  const rowSel = row => typeof row === 'string' ? `.ag-row[row-id="${row}"], .ag-row[row-index="${row}"]` : `.ag-row[row-index="${row}"]`;
  const cell = (row, col) => page.locator(`:is(${rowSel(row)}) .ag-cell[col-id="${col}"]`).first();
  const settle = () => page.waitForTimeout(60);
  const self = {
    page, seen, cell, settle, require,
    js: (fn, arg) => page.evaluate(`(${fn})(window.__api || gridApi, ${JSON.stringify(arg) ?? 'undefined'})`),
    t: async (row, col) => (await cell(row, col).innerText()).trim(),
    col: col => self.js(`(api, col) => { const out = []; api.forEachNodeAfterFilterAndSort(n => out.push(n)); return out.map(n => document.querySelector('.ag-row[row-id="' + CSS.escape(n.id) + '"] .ag-cell[col-id="' + col + '"]')?.innerText.trim() ?? null); }`, col),
    n: () => self.js('api => api.getDisplayedRowCount()'),
    btn: async label => { await page.getByRole('button', { name: label, exact: true }).first().click(); await settle(); },
    type: async (label, text) => { await page.getByPlaceholder(label).fill(text); await settle(); },
    click: async (row, col) => { await cell(row, col).click(); await settle(); },
    edit: async (row, col, text, key = 'Enter') => {
      await cell(row, col).dblclick();
      const input = page.locator('.ag-cell-inline-editing input, .ag-popup-editor input, .ag-popup-editor textarea').first();
      await input.fill(text);
      if (key) await input.press(key);
      await settle();
    },
    canEdit: async (row, col) => {
      await cell(row, col).dblclick();
      const on = await self.js('api => api.getEditingCells().length > 0');
      await page.keyboard.press('Escape');
      return on;
    },
    pick: async (row, col, text) => {
      await cell(row, col).dblclick();
      if (!await page.locator('.ag-list-item').first().isVisible().catch(() => false)) await page.locator('.ag-cell-inline-editing .ag-picker-field-wrapper').first().click().catch(() => {});
      await page.locator('.ag-list-item', { hasText: text }).first().click();
      await settle();
    },
    choices: async (row, col) => {
      await cell(row, col).dblclick();
      if (!await page.locator('.ag-list-item').first().isVisible().catch(() => false)) await page.locator('.ag-cell-inline-editing .ag-picker-field-wrapper').first().click().catch(() => {});
      const out = await page.locator('.ag-list-item').allInnerTexts();
      await page.keyboard.press('Escape');
      await page.keyboard.press('Escape');
      return out.map(s => s.trim());
    },
    check: async row => { await page.locator(`:is(${rowSel(row)}) .ag-selection-checkbox input`).first().click(); await settle(); },
    cls: (row, col, name) => cell(row, col).evaluate((el, n) => el.classList.contains(n), name),
    rowCls: (row, name) => page.locator(rowSel(row)).first().evaluate((el, n) => el.classList.contains(n), name),
    css: (row, col, name) => cell(row, col).evaluate((el, n) => getComputedStyle(el)[n], name),
    heads: async () => (await page.locator('.ag-header-cell-text').allInnerTexts()).map(s => s.trim()),
    groups: async () => (await page.locator('.ag-header-group-text').allInnerTexts()).map(s => s.trim()).filter(Boolean),
    wait: ms => page.waitForTimeout(ms),
    eq: (actual, expected, what = '') => {
      if (JSON.stringify(actual) !== JSON.stringify(expected)) throw new Error(`${what} 나온 값 ${JSON.stringify(actual)}, 기대 ${JSON.stringify(expected)}`);
    },
    ok: (value, what) => { if (!value) throw new Error(what || '거짓'); },
  };
  return self;
}

/** 클립보드는 브라우저에 하나뿐이라 쓰는 예제는 한 번에 하나씩 돌린다. */
let clipboard = Promise.resolve();
async function alone(work) {
  const before = clipboard;
  let done;
  clipboard = new Promise(r => { done = r; });
  await before;
  try { return await work(); } finally { done(); }
}

async function run(page, target, id, title, image) {
  const seen = { alerts: [], logs: [], requests: [], problems: [] };
  page.removeAllListeners();
  // 앞 예제가 떠날 때 묻는 창(beforeunload)은 이 예제의 알림이 아니다
  page.on('dialog', d => { if (d.type() !== 'beforeunload') seen.alerts.push(d.message()); d.accept(); });
  page.on('console', m => {
    const text = m.text();
    if (/^\*+|License|\* .*\*$/i.test(text)) return;
    if (['error', 'warning'].includes(m.type())) seen.problems.push(m.type() + ' ' + text.slice(0, 400));
    else if (m.type() === 'log') seen.logs.push(text);
  });
  page.on('pageerror', e => seen.problems.push(e.message));
  page.on('download', d => { seen.download = d; });
  let reply = null;
  seen.reply = r => { reply = r; };
  await page.unrouteAll();
  await page.route(ORIGIN + '**', async r => {
    const url = r.request().url().slice(ORIGIN.length - 1);
    if (url === '/') return r.fulfill({ contentType: 'text/html; charset=utf-8', body: page.__html });
    if (url === '/font') return r.fulfill({ body: page.__font, headers: { 'cache-control': 'max-age=3600' } });
    if (url === '/vendor.js') return r.fulfill({ contentType: TYPES.js, body: page.__vendor, headers: { 'cache-control': 'max-age=3600' } });
    const grid = /^\/js\/(ag-grid-(?:community|enterprise)\.min\.js)$/.exec(url);
    if (grid) return r.fulfill({ contentType: TYPES.js, body: dist(`${grid[1].replace('.min.js', '')}/dist/${grid[1]}`), headers: { 'cache-control': 'max-age=3600' } });
    if (url === '/favicon.ico') return r.fulfill({ status: 204 });
    const body = r.request().postData();
    seen.requests.push({ method: r.request().method(), url, body: body ? JSON.parse(body) : null });
    const answer = page.__server ? page.__server(url, body ? JSON.parse(body) : null) : {};
    if (answer === undefined || answer.status) return r.fulfill({ status: answer?.status ?? 404, contentType: 'application/json', body: JSON.stringify(answer?.body ?? {}) });
    return r.fulfill({ contentType: 'application/json; charset=utf-8', body: JSON.stringify(answer) });
  });
  const test = file(id + '.test.js');
  // 「// 서버」 로 시작하는 첫 줄 뒤의 server(url, body) 함수가 fetch 에 답한다
  const server = /^function server\([\s\S]*?^}/m.exec(test);
  page.__server = server ? eval(`(${server[0]})`) : null;
  page.__html = pageFor(target, id);
  await page.mouse.move(0, 0);
  await page.goto(ORIGIN);
  await page.waitForSelector('.ag-root', { timeout: 5000 });
  await page.evaluate(() => document.fonts.ready);
  await page.waitForTimeout(80);
  const g = helpers(page, seen);
  // 그림에 빈 바닥이 남지 않게 줄 수에 맞춰 그리드 높이를 줄인다
  await page.evaluate(max => {
    const api = window.__api || gridApi;
    const box = document.querySelector('.ag-root-wrapper').closest('[style*="400px"]');
    if (!box) return;
    let rows = 0;
    for (let i = 0; i < api.getDisplayedRowCount(); i++) rows += api.getDisplayedRowAtIndex(i)?.rowHeight || 42;
    const pinned = [...document.querySelectorAll('.ag-floating-top, .ag-floating-bottom, .ag-grid-pinned-top-rows, .ag-grid-pinned-bottom-rows')].reduce((s, e) => s + e.offsetHeight, 0);
    const paging = document.querySelector('.ag-paging-panel')?.offsetHeight || 0;
    const wide = document.querySelector('.ag-body-horizontal-scroll:not(.ag-hidden)')?.offsetHeight || 0;
    box.style.height = Math.min(max, Math.max(rows, 126) + document.querySelector('.ag-header').offsetHeight + pinned + paging + wide + 4) + 'px';
  }, MAX_GRID_HEIGHT);
  await page.waitForTimeout(60);
  const body = server ? test.replace(server[0], '') : test;
  const fn = new (Object.getPrototypeOf(async () => {}).constructor)(...Object.keys(g), body);
  await fn(...Object.values(g));
  const bad = await page.locator('.ag-cell, .ag-header-cell-text').evaluateAll(es => es.map(e => e.innerText.trim()).filter(s => /^(null|undefined|NaN|Invalid (Date|Number))$|\[object |NaN|undefined/.test(s)));
  if (bad.length) seen.problems.push('셀에 이상한 글: ' + bad.join(', '));
  if (seen.problems.length) throw new Error(seen.problems.join(' / '));
  if (SHOT && target === 'html' && image !== '-') {
    await page.waitForTimeout(500); // 행이 움직이는 도중에 찍지 않는다
    const box = await page.evaluate(() => Math.max(...[...document.querySelectorAll('.ag-root-wrapper, .ag-popup > *')].map(e => e.getBoundingClientRect().bottom)));
    await page.screenshot({ path: path.join(IMAGES, image), clip: { x: 0, y: 0, width: WIDTH, height: Math.ceil(box + MARGIN) } });
  }
}

(async () => {
  const list = file('list.tsv').trim().split('\n').map(l => l.split('\t'));
  const jobs = [];
  for (const [id, image, title] of list) {
    if (ONLY && !title.includes(ONLY) || Number(id) < FROM) continue;
    for (const target of TARGETS) jobs.push([target, id, title, image]);
  }
  if (SHOT && !ONLY && FROM === 1) {
    fs.rmSync(IMAGES, { recursive: true, force: true });
  }
  fs.mkdirSync(IMAGES, { recursive: true });
  const total = jobs.length;
  const vendorCode = await vendor();
  const font = fs.readFileSync(path.join(modules, 'node_modules/pretendard/dist/public/variable/PretendardVariable.ttf'));
  const browser = await chromium.launch({ args: ['--lang=ko-KR'], env: { ...process.env, LANGUAGE: 'ko', LC_ALL: 'C.UTF-8' } });
  const problems = [];
  await Promise.all(Array.from({ length: PAGES }, async () => {
    const context = await browser.newContext({ deviceScaleFactor: SCALE, locale: 'ko-KR', timezoneId: 'Asia/Seoul', viewport: { width: WIDTH, height: 620 }, permissions: ['clipboard-read', 'clipboard-write'] });
    context.setDefaultTimeout(4000);
    const page = await context.newPage();
    page.__vendor = vendorCode;
    page.__font = font;
    for (let j = jobs.shift(); j; j = jobs.shift()) {
      try { await (file(j[1] + '.test.js').includes('clipboard') ? alone(() => run(page, ...j)) : run(page, ...j)); } catch (x) { problems.push(`${j[0]} 「${j[2]}」: ${x.message.split('\n').slice(0, 3).join(' ')}`); }
    }
  }));
  await browser.close();
  problems.sort().forEach(p => console.log('문제 ' + p));
  console.log(`AG Grid ${JSON.parse(dist('ag-grid-community/package.json')).version}: ${total}번 돌림, 문제 ${problems.length}개`);
  process.exitCode = problems.length ? 1 : 0;
})();
