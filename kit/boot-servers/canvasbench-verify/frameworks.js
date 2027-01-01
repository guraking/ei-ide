// 예제를 Vue · React 컴포넌트로 바꾼 것을 실제로 띄웠다 없애 본다. verify.js 가 부른다.
const fs = require('fs');
const path = require('path');

const PAGE = '<!DOCTYPE html><meta charset="utf-8"><body><div id="root" style="width:700px"></div>';
const WAIT = 250;

async function bundle(npm, dir, rows, kind) {
  const load = (name) => require(require.resolve(name, { paths: [npm] }));
  const esbuild = load('esbuild');
  const sfc = load('@vue/compiler-sfc');
  const ext = kind === 'vue' ? 'vue' : 'jsx';
  const list = rows.map((r) => JSON.stringify(r.name) + ': () => import(' + JSON.stringify(path.resolve(dir, r.name + '.' + ext)) + ')').join(',\n');
  const mount = kind === 'vue'
    ? "import { createApp } from 'vue'; const show = (C, root) => { const app = createApp(C); app.mount(root); return () => app.unmount(); };"
    : "import { StrictMode, createElement } from 'react'; import { createRoot } from 'react-dom/client'; const show = (C, root) => { const r = createRoot(root); r.render(createElement(StrictMode, null, createElement(C))); return () => r.unmount(); };";
  const result = await esbuild.build({
    stdin: { contents: mount + '\nconst all = {' + list + "};\nwindow.mount = async (name) => { window.unmount = show((await all[name]()).default, document.getElementById('root')); };", resolveDir: npm },
    bundle: true, write: false, format: 'iife', jsx: 'automatic', logLevel: 'error', nodePaths: [path.join(npm, 'node_modules')],
    define: { 'process.env.NODE_ENV': '"development"', __VUE_OPTIONS_API__: 'true', __VUE_PROD_DEVTOOLS__: 'false', __VUE_PROD_HYDRATION_MISMATCH_DETAILS__: 'false' },
    plugins: [{
      name: 'vue',
      setup(build) {
        build.onLoad({ filter: /\.vue$/ }, (args) => {
          const { descriptor, errors } = sfc.parse(fs.readFileSync(args.path, 'utf8'), { filename: args.path });
          if (errors.length) {
            throw errors[0];
          }
          return { contents: sfc.compileScript(descriptor, { id: 'x', inlineTemplate: true }).content, loader: 'js' };
        });
      }
    }]
  });
  return result.outputFiles[0].text;
}

async function check(browser, script, row) {
  const problems = [];
  const page = await browser.newPage({ viewport: { width: 760, height: 640 } });
  page.on('pageerror', (e) => problems.push('오류: ' + e.message));
  page.on('console', (m) => ['error', 'warning'].includes(m.type()) && !m.text().includes('willReadFrequently') && problems.push('콘솔: ' + m.text()));
  await page.setContent(PAGE);
  await page.evaluate(() => {
    const real = window.requestAnimationFrame;
    window.frames2 = 0;
    window.requestAnimationFrame = (fn) => {
      window.frames2++;
      return real(fn);
    };
  });
  await page.addScriptTag({ content: script });
  await page.evaluate((name) => window.mount(name), row.name);
  await page.waitForFunction(() => window.frames2 > 3);            // 몇 장 그린 뒤에 본다
  await page.waitForTimeout(WAIT);
  const seen = await page.evaluate(() => {
    const own = [...document.querySelectorAll('#root > div > canvas')];
    const small = document.createElement('canvas');
    small.width = small.height = 90;
    const pen = small.getContext('2d');
    pen.drawImage(own[0], 0, 0, 90, 90);
    return { count: own.length, colors: new Set(new Uint32Array(pen.getImageData(0, 0, 90, 90).data.buffer)).size, running: window.frames2 };
  });
  if (seen.count !== 1) {
    problems.push('캔버스가 ' + seen.count + '개');
  }
  if (seen.colors < 2) {
    problems.push('아무것도 그리지 않음');
  }
  if (!seen.running) {
    problems.push('돌지 않음');
  }
  await page.evaluate(() => window.unmount());
  await page.waitForTimeout(60);
  const left = await page.evaluate(async () => {
    const before = window.frames2;
    await new Promise((done) => setTimeout(done, 120));
    return { frames: window.frames2 - before, nodes: document.querySelectorAll('#root *').length };
  });
  if (left.frames || left.nodes) {
    problems.push('없앤 뒤에도 남음: ' + JSON.stringify(left));
  }
  await page.close();
  return [...new Set(problems)];
}

module.exports = async (browser, npm, dir, rows, workers) => {
  let bad = 0;
  for (const kind of ['vue', 'react']) {
    const script = await bundle(path.resolve(npm), dir, rows, kind);
    const queue = [...rows];
    await Promise.all(Array.from({ length: workers }, async () => {
      while (queue.length) {
        const row = queue.shift();
        const problems = await check(browser, script, row).catch((e) => ['점검이 멈춤: ' + e.message.split('\n')[0]]);
        if (problems.length) {
          bad++;
          console.log(kind + ' ' + row.name + ' ' + row.title + '\n   ' + problems.join('\n   '));
        }
      }
    }));
    console.log(kind + ' ' + rows.length + '개 확인');
  }
  return bad;
};
