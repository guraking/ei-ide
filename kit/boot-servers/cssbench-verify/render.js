// 「예제 찾기」 CSS 레이아웃 예제를 크롬으로 하나씩 그려 넘침을 점검하고 그림(PNG)을 만든다. 쓰는 법은 README.md.
const crypto = require('crypto');
const fs = require('fs');
const path = require('path');
const { chromium } = require('playwright');

const RESOURCES = path.join(__dirname, '../src/main/resources/cssbench');
const IMAGES = path.join(RESOURCES, 'img');
const FONT = process.argv[2];
const REDRAW = process.argv.includes('--all');
const WIDTH = 480;
const MARGIN = 16;
const MAX_HEIGHT = 420;
const SCALE = 2;   // CssBenchDialog.PicturePanel.SHOT_SCALE 과 같다
const PAGES = 6;
const ORIGIN = 'http://shot.invalid/';   // 실제로 접속하지 않는다. 아래 route 가 답한다

function parse(text) {
  const out = [];
  for (const block of text.split(/^### /m).slice(1)) {
    const example = { title: block.split('\n')[0].trim() };
    for (const part of block.split(/^## /m)[0].split(/^--- /m).slice(1)) {
      const cut = part.indexOf('\n');
      example[part.slice(0, cut).trim()] = part.slice(cut + 1).replace(/^(\s*\n)+/, '').replace(/\s+$/, '');
    }
    out.push(example);
  }
  return out;
}

// CssExamples.Example.imageName() 과 같다
const imageName = e => crypto.createHash('sha256').update([e.HTML, e.CSS, e['그림'] || ''].join('\0')).digest('hex').slice(0, 12) + '.png';

// 그림 설정: 「폭 640」 「높이 300」 「여백 0」 「인쇄」 「넘침 허용」 「움직임」(애니메이션을 멈추지 않음) 「스크롤 .a 0 80」 「올림 .a」 「포커스 .a」 「열기 .a」(showModal) 「펼침 .a」(showPopover)
function settings(text) {
  const s = { actions: [] };
  for (const line of (text || '').split('\n').filter(Boolean)) {
    const [name, ...rest] = line.trim().split(/\s+/);
    if (['스크롤', '올림', '포커스', '열기', '펼침'].includes(name)) s.actions.push([name, ...rest]);
    else if (['폭', '높이', '여백', '인쇄', '넘침', '움직임'].includes(name)) s[name] = rest[0] === undefined ? true : rest[0];
    else throw new Error('모르는 그림 설정: ' + line);
  }
  return s;
}

async function act(page, [name, selector, x, y]) {
  const target = page.locator(selector).first();
  if (name === '스크롤') await target.evaluate((el, p) => el.scrollTo({ left: p[0], top: p[1], behavior: 'instant' }), [Number(x), Number(y)]);
  if (name === '올림') await target.hover();
  if (name === '포커스') await target.focus();
  if (name === '열기') await target.evaluate(el => el.showModal());
  if (name === '펼침') await target.evaluate(el => el.showPopover());
}

async function draw(page, e, problems) {
  const s = settings(e['그림']);
  const width = Number(s['폭'] || WIDTH);
  await page.mouse.move(0, 0);
  await page.emulateMedia({ media: s['인쇄'] ? 'print' : 'screen' });
  await page.setViewportSize({ width, height: Number(s['높이'] || 300) });
  const margin = s['여백'] === undefined ? MARGIN : Number(s['여백']);
  const html = `<!DOCTYPE html><html lang="ko"><head><meta charset="utf-8">
<style>@font-face{font-family:Shot;src:url(${ORIGIN}font);font-weight:45 920}
html{font:14px/1.5 Shot,sans-serif;color:#1f2937;background:#fff}body{margin:${margin}px}
button,input,select,textarea{font:inherit}</style>
<style>${e.CSS}</style></head><body>${e.HTML}</body></html>`;
  await page.unroute(ORIGIN);
  await page.route(ORIGIN, r => r.fulfill({ contentType: 'text/html; charset=utf-8', body: html }));
  await page.goto(ORIGIN);
  await page.evaluate(() => document.fonts.ready);
  for (const a of s.actions) await act(page, a);
  const report = await page.evaluate(() => {
    const found = [];
    const doc = document.documentElement;
    if (doc.scrollWidth > doc.clientWidth) found.push(`화면 넘침 ${doc.scrollWidth} > ${doc.clientWidth}`);
    for (const el of document.body.querySelectorAll('*')) {
      const c = getComputedStyle(el);
      if (c.overflowX === 'visible' && c.display !== 'inline' && el.clientWidth > 0 && el.scrollWidth > el.clientWidth + 1) {
        found.push(`${el.tagName.toLowerCase()}.${el.className}: 글이 칸을 넘침 ${el.scrollWidth} > ${el.clientWidth}`);
      }
    }
    // CSS 선택자가 아무것도 고르지 못하는 것. 마우스 · 체크 상태와 코드로 붙이는 is- 클래스는 떼고 본다
    const dead = [];
    const walk = rules => {
      for (const r of rules) {
        if (r.cssRules && !r.selectorText) walk(r.cssRules);
        else if (r.selectorText) {
          for (const one of r.selectorText.split(/,(?![^(]*\))/)) {
            const element = one.replace(/::[\w-]+(\([^)]*\))?/g, '');
            const plain = element.replace(/\.is-[\w-]+/g, '').replace(/:(hover|focus-visible|focus-within|focus|active|checked|disabled|invalid|user-invalid|placeholder-shown|modal|popover-open|empty|indeterminate|read-only)\b/g, '');
            const any = selector => { try { return !selector.trim() || document.querySelector(selector); } catch (x) { return null; } };
            if (!any(element) && !any(plain)) dead.push(one.trim());
          }
        }
      }
    };
    walk(document.styleSheets[1].cssRules);
    return { found, dead, bottom: Math.max(document.body.getBoundingClientRect().bottom, 0) };
  });
  if (!s['넘침']) report.found.forEach(f => problems.push(`${e.title}: ${f}`));
  report.dead.forEach(d => problems.push(`${e.title}: 고르는 것이 없는 선택자 ${d}`));
  const full = Math.ceil(report.bottom + margin);
  let height = s['높이'] ? Number(s['높이']) : full;
  if (height > MAX_HEIGHT) problems.push(`${e.title}: 그림이 너무 높음 ${height}`);
  if (!s['높이']) {
    await page.setViewportSize({ width, height });
    const scrollHeight = await page.evaluate(() => document.documentElement.scrollHeight);
    if (scrollHeight > height) await page.setViewportSize({ width, height: height = scrollHeight });
  }
  for (const a of s.actions) if (!s['높이'] && !['열기', '펼침'].includes(a[0])) await act(page, a);
  await page.screenshot({ path: path.join(IMAGES, imageName(e)), clip: { x: 0, y: 0, width, height }, animations: s['움직임'] ? 'allow' : 'disabled' });
}

(async () => {
  if (!FONT || !fs.existsSync(FONT)) throw new Error('쓰는 법: node render.js <한글 글꼴 파일> [--all]');
  const examples = parse(fs.readFileSync(path.join(RESOURCES, 'examples.txt'), 'utf8'));
  const names = new Set(examples.map(imageName));
  fs.mkdirSync(IMAGES, { recursive: true });
  for (const f of fs.readdirSync(IMAGES)) if (!names.has(f)) fs.rmSync(path.join(IMAGES, f));
  const queue = examples.filter(e => REDRAW || !fs.existsSync(path.join(IMAGES, imageName(e))));
  const drawn = queue.length;
  const problems = [];
  const font = fs.readFileSync(FONT);
  const browser = await chromium.launch({ args: ['--lang=ko-KR'], ignoreDefaultArgs: ['--hide-scrollbars'], env: { ...process.env, LANGUAGE: 'ko' } });
  const context = await browser.newContext({ deviceScaleFactor: SCALE, locale: 'ko-KR' });
  await context.route(ORIGIN + 'font', r => r.fulfill({ body: font, headers: { 'cache-control': 'max-age=3600' } }));
  await Promise.all(Array.from({ length: PAGES }, async () => {
    const page = await context.newPage();
    for (let e = queue.shift(); e; e = queue.shift()) {
      try { await draw(page, e, problems); } catch (x) { problems.push(`${e.title}: ${x.message.split('\n')[0]}`); }
    }
  }));
  await browser.close();
  problems.forEach(p => console.log('문제 ' + p));
  console.log(`예제 ${examples.length}개, 그림 ${drawn}개 새로 그림, 문제 ${problems.length}개`);
  process.exitCode = problems.length ? 1 : 0;
})();
