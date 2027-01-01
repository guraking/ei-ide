// 「예제 찾기」 Vue · React 예제를 타입 점검하고 크롬에서 Vue · React, TypeScript · JavaScript 네 가지로 돌린 뒤 JavaScript 코드와 그림을 만든다. 쓰는 법은 README.md.
const fs = require('fs');
const path = require('path');
const { execFileSync } = require('child_process');
const { createRequire } = require('module');
const { chromium } = require('playwright');
const { RESOURCES, parse, files, names } = require('./examples');

const [npmFolder, ...options] = process.argv.slice(2);
if (!npmFolder) throw new Error('쓰는 법: node verify.js <npm 폴더> [--file 01] [--only 글] [--no-types] [--write] [--preview 폴더]');
const NPM = path.resolve(npmFolder);
const load = createRequire(path.join(NPM, 'package.json'));
const esbuild = load('esbuild');
const sfc = load('@vue/compiler-sfc');
const toJs = require('./to-js')(load('typescript'), sfc);
const option = name => options.includes(name) ? options[options.indexOf(name) + 1] : '';
const STRICT = options.includes('--strict');   // React 를 StrictMode 로 돌린다(정리 안 한 effect 찾기). 요청 수를 세는 점검은 걸릴 수 있다
const WRITE = options.includes('--write');
const PREVIEW = option('--preview');
const ONLY = option('--only');
const ORIGIN = 'http://localhost/';   // 실제로 접속하지 않는다. 아래 route 가 답한다
const WIDTH = 640;
const MARGIN = 16;
const MAX_HEIGHT = 460;
const SCALE = 2;   // VueReactBenchDialog 의 SHOT_SCALE 과 같다
const PAGES = 4;
const NOW = '2026-12-23T10:00:00+09:00';
const VENDOR = ['vue', 'vue-router', 'pinia', 'react', 'react/jsx-runtime', 'react-dom', 'react-dom/client', 'react-router-dom', 'zustand', 'zustand/middleware', 'zustand/shallow', 'axios'];
const STYLE = fs.readFileSync(path.join(__dirname, 'base.css'), 'utf8');
const WORK = path.join(NPM, 'work' + (option('--file') || 'all') + (STRICT ? 'strict' : ''));

async function vendor() {
  const entry = VENDOR.map((n, i) => `import * as m${i} from ${JSON.stringify(n)};`).join('\n')
    + `\nconst mods = {${VENDOR.map((n, i) => `${JSON.stringify(n)}: { ...m${i}, __esModule: true }`).join(',')}};
${STRICT ? `const client = mods['react-dom/client'], React = mods.react;
mods['react-dom/client'] = { ...client, createRoot: (...a) => { const root = client.createRoot(...a); return { render: x => root.render(React.createElement(React.StrictMode, null, x)), unmount: () => root.unmount() }; } };` : ''}
window.require = n => { if (!mods[n]) throw new Error('모르는 import: ' + n); return mods[n]; };`;
  const out = await esbuild.build({ stdin: { contents: entry, resolveDir: NPM }, bundle: true, write: false, minify: true, keepNames: true, format: 'iife', mainFields: ['module', 'browser', 'main'],
    define: { 'process.env.NODE_ENV': '"development"', 'import.meta.env': '{}', 'import.meta.hot': 'undefined', __VUE_OPTIONS_API__: 'true', __VUE_PROD_DEVTOOLS__: 'false', __VUE_PROD_HYDRATION_MISMATCH_DETAILS__: 'false' } });
  return out.outputFiles[0].text;
}

const vuePlugin = dir => ({
  name: 'vue',
  setup(build) {
    build.onResolve({ filter: /^@\// }, a => ({ path: path.join(dir, fs.readdirSync(dir).find(n => n.replace(/\.\w+$/, '') === a.path.slice(2)) ?? a.path.slice(2)) }));
    build.onLoad({ filter: /\.vue$/ }, a => {
      const id = path.basename(a.path, '.vue');
      const { descriptor, errors } = sfc.parse(fs.readFileSync(a.path, 'utf8'), { filename: a.path });
      if (errors.length) throw errors[0];
      const scoped = descriptor.styles.some(s => s.scoped);
      const ts = (descriptor.scriptSetup ?? descriptor.script)?.lang === 'ts';
      let code = descriptor.scriptSetup || descriptor.script
        ? sfc.compileScript(descriptor, { id, inlineTemplate: !!descriptor.scriptSetup, genDefaultAs: 'comp', templateOptions: { scoped, id } }).content : 'const comp = {};';
      if (!descriptor.scriptSetup && descriptor.template) {
        const t = sfc.compileTemplate({ source: descriptor.template.content, filename: a.path, id, scoped, compilerOptions: { bindingMetadata: {} } });
        if (t.errors.length) throw t.errors[0];
        code += '\n' + t.code.replace('export function render', 'function render') + '\ncomp.render = render;';
      }
      const css = descriptor.styles.map(s => sfc.compileStyle({ source: s.content, id: 'data-v-' + id, filename: a.path, scoped: s.scoped }).code).join('\n');
      code += `\ncomp.__name ??= ${JSON.stringify(id)};${scoped ? `comp.__scopeId = 'data-v-${id}';` : ''}\nexport default comp; export const __esModule = true;`;
      if (css) code += `\n{ const s = document.createElement('style'); s.textContent = ${JSON.stringify(css)}; document.head.append(s); }`;
      return { contents: code, loader: ts ? 'ts' : 'js', resolveDir: dir };
    });
    build.onLoad({ filter: /\.css$/ }, a => ({ loader: 'js', contents: `const s = document.createElement('style'); s.textContent = ${JSON.stringify(fs.readFileSync(a.path, 'utf8'))}; document.head.append(s);` }));
  },
});

const MOUNT = {
  vue: name => `import App from './${name}';
import { createApp } from 'vue'; import { createPinia } from 'pinia'; import { createRouter, createWebHistory } from 'vue-router';
const router = createRouter({ history: createWebHistory(), routes: [{ path: '/:all(.*)*', component: App }] });
const app = createApp(App).use(createPinia()).use(router); router.isReady().then(() => app.mount('#app'));`,
  react: (name, own) => `import App from './${name}'; import { createElement } from 'react'; import { createRoot } from 'react-dom/client'; import { BrowserRouter } from 'react-router-dom';
createRoot(document.getElementById('app')).render(${own ? 'createElement(App)' : 'createElement(BrowserRouter, null, createElement(App))'});`,
};

async function bundle(dir, fw, list) {
  const main = list.find(f => /^main\./.test(f.name));
  const own = list.some(f => /<BrowserRouter|<RouterProvider|<MemoryRouter|<HashRouter/.test(f.text));
  const out = await esbuild.build({ stdin: { contents: main ? `import './${main.name}';` : MOUNT[fw](list[0].name, own), resolveDir: dir, loader: 'js' }, bundle: true, write: false, format: 'cjs', jsx: 'automatic',
    external: VENDOR, plugins: [vuePlugin(dir)], logLevel: 'silent' });
  return out.outputFiles[0].text;
}

/** 「확인」 영역이 쓰는 함수. Vue 와 React 가 같은 화면이어야 하므로 어느 쪽인지는 알려 주지 않는다. */
function helpers(page, seen) {
  const settle = () => page.waitForTimeout(40);
  const field = name => page.getByLabel(name, { exact: true }).or(page.getByPlaceholder(name, { exact: true })).first();
  const button = name => page.getByRole('button', { name, exact: true }).or(page.getByRole('link', { name, exact: true })).or(page.getByRole('tab', { name, exact: true })).first();
  const until = async (work, what) => {
    let last;
    for (let i = 0; i < 40; i++) {
      last = await work();
      if (last === true) return;
      await page.waitForTimeout(50);
    }
    throw new Error(`${what} (마지막 값 ${JSON.stringify(last)})`);
  };
  const body = () => page.locator('body').innerText();
  return {
    page, seen, field, button, settle, until,
    text: async sel => (await page.locator(sel).first().innerText()).trim(),
    texts: async sel => (await page.locator(sel).allInnerTexts()).map(s => s.trim().replace(/\s+/g, ' ')),
    count: sel => page.locator(sel).count(),
    value: async name => field(name).inputValue(),
    click: async name => { await button(name).click(); await settle(); },
    clickOn: async sel => { await page.locator(sel).first().click(); await settle(); },
    clickText: async t => { await page.getByText(t, { exact: true }).first().click(); await settle(); },
    fill: async (name, v) => { await field(name).fill(v); await settle(); },
    type: async (name, v) => { await field(name).pressSequentially(v, { delay: 10 }); await settle(); },
    select: async (name, label) => { await field(name).selectOption(label); await settle(); },
    check: async (name, on = true) => { await field(name).setChecked(on); await settle(); },
    key: async k => { await page.keyboard.press(k); await settle(); },
    see: t => until(async () => (await body()).includes(t) || (await body()).slice(0, 300), `화면에 「${t}」 가 없음`),
    gone: t => until(async () => !(await body()).includes(t), `화면에 「${t}」 가 남아 있음`),
    wait: ms => page.waitForTimeout(ms),
    shot: async () => { seen.shot = await seen.take(); },
    eq: (actual, expected, what = '') => {
      if (JSON.stringify(actual) !== JSON.stringify(expected)) throw new Error(`${what} 나온 값 ${JSON.stringify(actual)}, 기대 ${JSON.stringify(expected)}`);
    },
    ok: (value, what) => { if (!value) throw new Error(what || '거짓'); },
  };
}

function match(routes, method, pathname) {
  for (const [key, work] of Object.entries(routes)) {
    const [m, pattern] = key.split(' ');
    const names = [];
    const re = new RegExp('^' + pattern.replace(/:(\w+)/g, (_, n) => { names.push(n); return '([^/]+)'; }) + '$');
    const hit = m === method && re.exec(pathname);
    if (hit) return { work, path: Object.fromEntries(names.map((n, i) => [n, decodeURIComponent(hit[i + 1])])) };
  }
  return null;
}

async function run(page, e, code) {
  const seen = { alerts: [], confirms: [], logs: [], requests: [], problems: [], ignore: [], answer: true };
  page.removeAllListeners();
  page.on('dialog', d => {
    if (d.type() === 'beforeunload') { seen.left = true; return d.accept(); }
    (d.type() === 'confirm' ? seen.confirms : seen.alerts).push(d.message());
    return seen.answer === false ? d.dismiss() : d.accept(typeof seen.answer === 'string' ? seen.answer : undefined);
  });
  page.on('console', m => {
    const text = m.text();
    if (['error', 'warning'].includes(m.type()) && !text.startsWith('Failed to load resource')) seen.problems.push(m.type() + ' ' + text.slice(0, 400));
    else if (m.type() === 'log') seen.logs.push(text);
  });
  page.on('pageerror', x => seen.problems.push('예외 ' + x.message));
  page.on('download', d => { seen.download = d; });
  const routes = e.server ? new Function(e.server)() : {};
  await page.unrouteAll();
  await page.route('**/*', async r => {
    const req = r.request();
    const url = new URL(req.url());
    if (req.url().startsWith('blob:') || req.url().startsWith('data:')) return r.continue();
    if (url.pathname === '/__font') return r.fulfill({ body: page.__font, headers: { 'cache-control': 'max-age=3600' } });
    if (url.pathname === '/__vendor.js') return r.fulfill({ contentType: 'text/javascript', body: page.__vendor, headers: { 'cache-control': 'max-age=3600' } });
    if (!url.pathname.startsWith('/api/')) {
      if (req.resourceType() !== 'document') return r.fulfill({ status: 204 });
      return r.fulfill({ contentType: 'text/html; charset=utf-8', body: `<!DOCTYPE html><html lang="ko"><head><meta charset="utf-8"><title>Moa</title><style>${STYLE}</style><script src="/__vendor.js"></script></head>
<body><div id="app"></div><script>(() => { const module = { exports: {} }; const exports = module.exports; ${code.replace(/<\/script/g, '<\\/script')}\n})();</script></body></html>` });
    }
    const pathname = url.pathname.slice('/api'.length);
    const type = req.headers()['content-type'] ?? '';
    const raw = req.postDataBuffer()?.toString('utf8') ?? null;
    const body = raw && type.includes('json') ? JSON.parse(raw) : raw;
    const params = {};
    for (const k of new Set(url.searchParams.keys())) { const all = url.searchParams.getAll(k); params[k] = all.length > 1 ? all : all[0]; }
    const call = { method: req.method(), url: pathname, params, body, headers: req.headers() };
    seen.requests.push(call);
    const hit = match(routes, req.method(), pathname);
    if (!hit) { seen.problems.push(`서버 영역에 없는 요청 ${req.method()} ${pathname}`); return r.fulfill({ status: 404 }); }
    const a = await hit.work({ ...call, path: hit.path, count: seen.requests.filter(q => q.method === call.method && q.url === pathname).length });
    const special = a && typeof a === 'object' && ['$status', '$delay', '$fail', '$file', '$headers'].some(k => k in a);
    if (special && a.$delay) await new Promise(done => setTimeout(done, a.$delay));
    try {
      if (special && a.$fail) return await r.abort('connectionfailed');
      if (special && a.$file !== undefined) return await r.fulfill({ body: a.$file, contentType: a.$type ?? 'application/octet-stream', headers: a.$headers ?? {} });
      const answer = special ? a.body : a;
      await r.fulfill({ status: special && a.$status || 200, headers: special && a.$headers || {}, contentType: 'application/json; charset=utf-8', body: answer === undefined ? '' : JSON.stringify(answer) });
    } catch { /* 화면이 취소한 요청 */ }
  });
  await page.setViewportSize({ width: WIDTH, height: MAX_HEIGHT });
  await page.mouse.move(0, 0);
  seen.take = async () => {
    await page.waitForTimeout(80);
    const size = await page.evaluate(() => {
      // base.css 의 윗여백은 화면에 고정한 배경 · 팝업에는 걸리지 않아야 한다
      document.querySelectorAll('#app > *').forEach(x => { const c = getComputedStyle(x); if (c.position === 'fixed' && c.marginTop === '8px') x.style.marginTop = '0'; });
      const inner = Math.max(...[...document.body.querySelectorAll('*')].filter(x => x.checkVisibility() && !['SCRIPT', 'STYLE'].includes(x.tagName) && !x.hasAttribute('data-full')).map(x => {
        const s = getComputedStyle(x);
        return s.position === 'fixed' && x.clientHeight >= innerHeight ? 0 : x.getBoundingClientRect().bottom;
      }), 0);
      // innerText 에는 입력값이 없다. Vue 와 React 의 입력값도 견주게 뒤에 붙인다
      const values = [...document.querySelectorAll('input, select, textarea')].filter(x => x.checkVisibility())
        .map(x => ['checkbox', 'radio'].includes(x.type) ? x.checked : x.type === 'file' ? x.files.length : x.tagName === 'SELECT' ? [...x.selectedOptions].map(o => o.text).join() : x.value);
      return { bottom: inner, wide: document.documentElement.scrollWidth, text: document.body.innerText.trim().replace(/\s+/g, ' ') + (values.length ? ` ⟦${values.join(' | ')}⟧` : '') };
    });
    if (size.wide > WIDTH) seen.problems.push(`화면이 옆으로 넘침 ${size.wide} > ${WIDTH}`);
    const height = Math.min(MAX_HEIGHT, Math.ceil(size.bottom + MARGIN));
    return { text: size.text, png: await page.screenshot({ clip: { x: 0, y: 0, width: WIDTH, height }, animations: 'disabled', caret: 'hide' }) };
  };
  const start = /^\/\/ 주소: (\S+)/m.exec(e.test);
  await page.goto(ORIGIN + (start ? start[1].replace(/^\//, '') : ''));
  await page.evaluate(() => document.fonts.ready);
  await page.waitForFunction(() => document.getElementById('app').childNodes.length > 0, null, { timeout: 3000 }).catch(() => { throw new Error('아무것도 그려지지 않음 ' + seen.problems.join(' / ')); });
  await page.waitForTimeout(60);
  const g = helpers(page, seen);
  const fn = new (Object.getPrototypeOf(async () => {}).constructor)(...Object.keys(g), e.test);
  try { await fn(...Object.values(g)); } catch (x) { x.message += seen.problems.length ? ' | ' + seen.problems.join(' / ') : ''; throw x; }
  const shot = seen.shot ?? await seen.take();
  const problems = seen.problems.filter(p => !seen.ignore.some(re => re.test(p)));
  if (/\b(undefined|NaN|Invalid Date)\b|\[object /.test(shot.text)) problems.push('화면에 이상한 글: ' + shot.text.slice(0, 200));
  if (problems.length) throw new Error(problems.join(' / '));
  return shot;
}

function put(dir, list) {
  fs.mkdirSync(dir, { recursive: true });
  list.forEach(f => fs.writeFileSync(path.join(dir, f.name), f.text + '\n'));
}

/** strict 로 타입을 본다. Vue 는 vue-tsc, React 는 tsc. */
function types(all) {
  const out = [];
  for (const fw of ['vue', 'react']) {
    const root = path.join(WORK, 'ts', fw);
    fs.writeFileSync(path.join(root, 'env.d.ts'), "declare module '*.css';\n");
    fs.writeFileSync(path.join(root, 'tsconfig.json'), JSON.stringify({ compilerOptions: { strict: true, noEmit: true, skipLibCheck: true, target: 'ES2023', lib: ['ES2023', 'DOM', 'DOM.Iterable'], module: 'ESNext', moduleResolution: 'bundler',
      verbatimModuleSyntax: true, noUnusedLocals: true, noUnusedParameters: true, allowImportingTsExtensions: true, types: [], ...(fw === 'react' ? { jsx: 'react-jsx' } : {}), paths: { '@/api': [path.join(RESOURCES, 'api.ts')] } },
      include: ['**/*'] }));
    // resources 의 api.ts 는 node_modules 밖이라 axios 를 못 찾는다. 예제 폴더마다 있는 사본으로 본다
    const cfg = JSON.parse(fs.readFileSync(path.join(root, 'tsconfig.json')));
    fs.copyFileSync(path.join(RESOURCES, 'api.ts'), path.join(root, 'api.ts'));
    cfg.compilerOptions.paths = { '@/api': ['./api.ts'] };
    fs.writeFileSync(path.join(root, 'tsconfig.json'), JSON.stringify(cfg));
    try { execFileSync(process.execPath, [path.join(NPM, 'node_modules', fw === 'vue' ? 'vue-tsc/bin/vue-tsc.js' : 'typescript/bin/tsc'), '-p', root], { cwd: root, stdio: 'pipe', maxBuffer: 1 << 26 }); }
    catch (x) {
      const text = String(x.stdout) + String(x.stderr);
      out.push(...text.split('\n').filter(l => /error/.test(l)).map(l => `${fw} 타입 ${l.replace(/^(\d+)\//, (_, i) => `「${all[i].title}」 `)}`));
    }
  }
  return out;
}

(async () => {
  const all = names().filter(n => !option('--file') || n.startsWith(option('--file'))).flatMap(parse).filter(e => !ONLY || e.title.includes(ONLY));
  const problems = [];
  fs.rmSync(WORK, { recursive: true, force: true });
  const titles = new Set();
  const jobs = [];
  all.forEach((e, i) => {
    if (titles.has(e.group + e.title)) problems.push(`「${e.title}」: 같은 그룹에 같은 제목`);
    titles.add(e.group + e.title);
    e.list = {};
    try {
      for (const fw of ['vue', 'react']) {
        e.list['ts ' + fw] = files(e, fw, e[fw], false);
        e.list['js ' + fw] = files(e, fw, toJs(e[fw]), true);
      }
    } catch (x) { problems.push(`「${e.title}」 JavaScript 변환: ${x.message}`); return; }
    for (const [k, list] of Object.entries(e.list)) {
      const [lang, fw] = k.split(' ');
      const dir = path.join(WORK, lang, fw, String(i));
      put(dir, list);
      if (!STRICT || k === 'ts react') jobs.push({ e, lang, fw, dir, list });
    }
  });
  const total = jobs.length;
  if (!options.includes('--no-types') && total) problems.push(...types(all));
  const vendorCode = await vendor();
  const font = fs.readFileSync(path.join(NPM, 'node_modules/pretendard/dist/public/variable/PretendardVariable.ttf'));
  const browser = await chromium.launch({ args: ['--lang=ko-KR'], env: { ...process.env, LANGUAGE: 'ko', LC_ALL: 'C.UTF-8' } });
  await Promise.all(Array.from({ length: PAGES }, async () => {
    for (let j = jobs.shift(); j; j = jobs.shift()) {
      const context = await browser.newContext({ deviceScaleFactor: SCALE, locale: 'ko-KR', timezoneId: 'Asia/Seoul', permissions: ['clipboard-read', 'clipboard-write'] });
      context.setDefaultTimeout(3000);
      context.setDefaultNavigationTimeout(20000);
      await context.addInitScript(now => {
        const Real = Date;
        const shift = new Real(now).getTime() - Real.now();
        window.Date = class extends Real {
          constructor(...a) { if (a.length) super(...a); else super(Real.now() + shift); }
          static now() { return Real.now() + shift; }
        };
      }, NOW);
      const page = await context.newPage();
      page.__vendor = vendorCode;
      page.__font = font;
      try { (j.e.shots ??= {})[j.lang + ' ' + j.fw] = await run(page, j.e, await bundle(j.dir, j.fw, j.list)); }
      catch (x) { problems.push(`「${j.e.title}」 ${j.fw} ${j.lang}: ${x.message.split('\n').slice(0, 4).join(' ')}`); }
      await context.close();
    }
  }));
  await browser.close();
  for (const e of all) {
    const texts = new Set(Object.values(e.shots ?? {}).map(s => s.text));
    if (texts.size > 1 && !/^\/\/ 화면 다름:/m.test(e.test)) problems.push(`「${e.title}」: Vue 와 React 화면 글이 다름\n    ${[...texts].map(t => t.slice(0, 300)).join('\n    ')}`);
  }
  if (PREVIEW) {
    fs.mkdirSync(PREVIEW, { recursive: true });
    all.forEach((e, i) => { for (const [k, s] of Object.entries(e.shots ?? {})) if (k.startsWith('ts')) fs.writeFileSync(path.join(PREVIEW, `${String(i + 1).padStart(3, '0')}-${k.slice(3)}.png`), s.png); });
  }
  if (WRITE && !problems.length) {
    const keep = new Set(names().flatMap(parse).map(e => e.key));
    for (const [folder, end] of [['img', '.png'], ['js', '.txt']]) {
      fs.mkdirSync(path.join(RESOURCES, folder), { recursive: true });
      for (const f of fs.readdirSync(path.join(RESOURCES, folder))) if (!keep.has(path.parse(f).name)) fs.rmSync(path.join(RESOURCES, folder, f));
      for (const e of all) {
        fs.writeFileSync(path.join(RESOURCES, folder, e.key + end), end === '.png' ? e.shots['ts vue'].png
          : ['vue', 'react'].flatMap(fw => toJs(e[fw]).map(f => `--- ${fw === 'vue' ? 'Vue' : 'React'} ${f.name}\n${f.text}\n`)).join('\n'));
      }
    }
  }
  problems.sort().forEach(p => console.log('문제 ' + p));
  console.log(`예제 ${all.length}개, ${total}번 돌림, 문제 ${problems.length}개`);
  process.exitCode = problems.length ? 1 : 0;
})();
