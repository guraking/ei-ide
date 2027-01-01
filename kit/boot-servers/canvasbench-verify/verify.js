// 캔버스 작업대 예제를 실제 Chromium 에서 돌려 본다. 쓰는 법은 README.md.
const fs = require('fs');
const path = require('path');
const { chromium } = require('playwright');

const [dir, ...flags] = process.argv.slice(2);
const value = (name) => (flags.includes(name) ? flags[flags.indexOf(name) + 1] : null);
const only = value('--only');
const shots = value('--shots');
const npm = value('--npm');              // 있으면 Vue · React 로 바꾼 것도 띄워 본다
const write = flags.includes('--write'); // 모두 통과하면 확인한 예제의 지문을 쓴다
const CHECKED = path.join(__dirname, '../src/main/resources/canvasbench/checked.txt');
const WORKERS = 4;
const SLOW_MS = 12;           // 한 장 그리는 데 이보다 오래 걸리면 알린다(60장/초는 16ms)

const rows = fs.readFileSync(path.join(dir, 'list.tsv'), 'utf8').trim().split('\n').map((l) => l.split('\t'))
  .map(([name, group, title, ...knobs]) => ({ name, group, title, knobs: knobs.map((k) => k.split(' ')) }))
  .filter((r) => !only || (r.group + ' ' + r.title).includes(only) || only.split(',').includes(r.name));

// 화면을 줄여 몇 가지 색이 보이는지 센다. 한 가지면 아무것도 안 그린 것이다.
const colors = () => {
  const small = document.createElement('canvas');
  small.width = 160;
  small.height = 100;
  const pen = small.getContext('2d');
  pen.drawImage(canvas, 0, 0, 160, 100);
  const data = new Uint32Array(pen.getImageData(0, 0, 160, 100).data.buffer);
  return new Set(data).size;
};

async function check(browser, row) {
  const problems = [];
  const page = await browser.newPage({ viewport: { width: 760, height: 560 } });
  page.on('pageerror', (e) => problems.push('오류: ' + e.message));
  page.on('console', (m) => m.type() === 'error' && problems.push('콘솔: ' + m.text()));
  page.on('request', (r) => !r.url().startsWith('file:') && !r.url().startsWith('data:') && !r.url().startsWith('blob:') && problems.push('바깥 요청: ' + r.url()));
  // 그리는 데 걸린 시간을 잰다
  await page.addInitScript(() => {
    const real = window.requestAnimationFrame;
    window.spent = [];
    window.requestAnimationFrame = (fn) => real((now) => {
      const from = performance.now();
      fn(now);
      window.spent.push(performance.now() - from);
    });
  });
  await page.goto('file://' + path.resolve(dir, row.name + '.html'));
  await page.waitForTimeout(700);
  if (shots) {
    fs.mkdirSync(shots, { recursive: true });
    await page.screenshot({ path: path.join(shots, row.name + '.png') });
  }
  const before = await page.evaluate(colors);
  if (before < 2) {
    problems.push('아무것도 그리지 않음');
  }
  const ms = await page.evaluate(() => { const s = [...window.spent].sort((a, b) => a - b); return s[Math.floor(s.length / 2)] || 0; });
  if (ms > SLOW_MS) {
    problems.push('느림: 한 장 ' + ms.toFixed(1) + 'ms');
  }
  // 슬라이더 양 끝
  for (const [key, min, max] of row.knobs) {
    const has = await page.evaluate((k) => k in option, key);
    if (!has) {
      problems.push('option 에 없는 값: ' + key);
    }
    for (const v of min === 'text' ? ["'가나 다'", "''"] : [min, max]) {
      await page.evaluate((code) => { const s = document.createElement('script'); s.textContent = code; document.body.append(s); }, 'option.' + key + ' = ' + v);
      await page.waitForTimeout(90);
    }
  }
  // 아무 데나 누르고 끌고 돌리고 키 누르기
  const box = await page.locator('#canvas').boundingBox();
  let seed = 7;
  const rnd = () => (seed = seed * 16807 % 2147483647) / 2147483647;
  for (let i = 0; i < 8; i++) {
    await page.mouse.move(box.x + 5 + rnd() * (box.width - 10), box.y + 5 + rnd() * (box.height - 10));
    if (i === 3) {
      await page.keyboard.down('Shift');
    }
    await page.mouse.down({ button: i === 5 ? 'right' : 'left' });
    await page.mouse.move(box.x + 5 + rnd() * (box.width - 10), box.y + 5 + rnd() * (box.height - 10), { steps: 4 });
    await page.mouse.up({ button: i === 5 ? 'right' : 'left' });
    await page.keyboard.up('Shift');
  }
  await page.mouse.dblclick(box.x + box.width / 2, box.y + box.height / 2);
  await page.keyboard.press('Escape');
  await page.mouse.wheel(0, -300);
  for (const key of ['ArrowLeft', 'ArrowRight', 'ArrowUp', 'ArrowDown', ' ', 'Enter', 'Escape', 'Delete']) {
    await page.keyboard.press(key);
  }
  for (const b of await page.locator('button').all()) {
    for (let i = 0; i < 2 && await b.isVisible() && await b.isEnabled({ timeout: 500 }).catch(() => false); i++) {
      await b.click({ timeout: 1000 }).catch(async (e) => await b.isEnabled({ timeout: 500 }).catch(() => false) && problems.push('버튼을 못 누름: ' + e.message.split('\n')[0]));
    }
    await page.waitForTimeout(30);
  }
  // 좁게 · 아주 작게(숨긴 탭) · 다시 크게
  for (const [w, h] of [[340, 480], [60, 40], [1400, 800]]) {
    await page.setViewportSize({ width: w, height: h });
    await page.waitForTimeout(90);
    if (w === 340) {
      const wide = await page.evaluate(() => document.documentElement.scrollWidth - innerWidth);
      if (wide > 0) {
        problems.push('좁은 화면에서 옆으로 넘침 ' + wide);
      }
    }
  }
  await page.waitForTimeout(150);
  const frames = await page.evaluate(() => new Promise((done) => { const n = window.spent.length; setTimeout(() => done(window.spent.length - n), 200); }));
  if (!frames) {
    problems.push('그리기가 멈춤');
  }
  await page.close();
  return { problems: [...new Set(problems)], ms };
}

(async () => {
  const browser = await chromium.launch();
  const queue = [...rows];
  const slow = [];
  let bad = 0;
  await Promise.all(Array.from({ length: WORKERS }, async () => {
    while (queue.length) {
      const row = queue.shift();
      const { problems, ms } = await check(browser, row).catch((e) => ({ problems: ['점검이 멈춤: ' + e.message.split('\n')[0]], ms: 0 }));
      slow.push([ms, row.title]);
      if (problems.length) {
        bad++;
        console.log(row.name + ' ' + row.group + ' · ' + row.title + '\n   ' + problems.join('\n   '));
      }
    }
  }));
  const logic = require('./logic');
  bad += await logic(browser, dir, rows);
  for (const title of only ? [] : logic.titles.filter((t) => !rows.some((r) => r.title === t))) {
    bad++;
    console.log('제목이 바뀌어 답을 못 견줌: ' + title);
  }
  if (npm) {
    bad += await require('./frameworks')(browser, npm, dir, rows, WORKERS);
  }
  await browser.close();
  if (write && !bad && npm && !only) {
    fs.copyFileSync(path.join(dir, 'hash.txt'), CHECKED);
  }
  console.log('가장 무거운 것: ' + slow.sort((a, b) => b[0] - a[0]).slice(0, 5).map(([ms, t]) => t + ' ' + ms.toFixed(1) + 'ms').join(', '));
  console.log(rows.length + '개 가운데 ' + bad + '개에 문제');
  process.exit(bad ? 1 : 0);
})();
