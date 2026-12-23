// 예제 파일(src/main/resources/vuereact/*.txt) 읽기. 모양과 이름 규칙은 VueReactExamples.java 와 같다.
const crypto = require('crypto');
const fs = require('fs');
const path = require('path');

const RESOURCES = path.join(__dirname, '../src/main/resources/vuereact');
const trimBlank = s => s.replace(/^(?:[ \t]*\n)+/, '').replace(/\s+$/, '');

function parse(name) {
  const out = [];
  let group = '';
  let e = null;
  let part = null;
  for (const line of fs.readFileSync(path.join(RESOURCES, name), 'utf8').split(/\r?\n/)) {
    if (line.startsWith('## ')) { group = line.slice(3).trim(); e = null; }
    else if (line.startsWith('### ')) out.push(e = { file: name, group, title: line.slice(4).trim(), description: [], parts: [], part: part = null });
    else if (e && line.startsWith('--- ')) e.parts.push(part = { name: line.slice(4).trim(), text: '' });
    else if (part) part.text += line + '\n';
    else if (e && line.startsWith('> ')) e.description.push(line.slice(2).trim());
    else if (line.trim()) throw new Error(`${name}: 예제 밖에 글이 있음: ${line}`);
  }
  for (const x of out) {
    x.parts.forEach(p => { p.text = trimBlank(p.text); });
    const own = fw => x.parts.filter(p => p.name.startsWith(fw + ' ')).map(p => ({ name: p.name.slice(fw.length + 1), text: p.text }));
    const one = n => x.parts.find(p => p.name === n)?.text ?? '';
    Object.assign(x, { vue: own('Vue'), react: own('React'), css: one('CSS'), server: one('서버'), test: one('확인') });
    x.key = crypto.createHash('sha256').update(x.parts.map(p => p.name + '\0' + p.text + '\0').join('')).digest('hex').slice(0, 12);
    const unknown = x.parts.filter(p => !/^((Vue|React) \S+|CSS|서버|확인)$/.test(p.name));
    if (unknown.length || !x.vue.length || !x.react.length || !x.test || !x.description.length) throw new Error(`${name} 「${x.title}」: 설명 · Vue · React · 확인이 모두 있어야 함 ${unknown.map(p => p.name)}`);
  }
  return out;
}

/** 복사해 갈 파일들: 공통 CSS 를 붙이고(Vue 는 style 블록, React 는 CSS 파일 + import), @/api 를 쓰면 api 파일을 더한다. VueReactExamples.files 와 같다. */
function files(e, fw, sources, js) {
  const out = sources.map(f => ({ ...f }));
  const base = out[0].name.replace(/\.\w+$/, '');
  if (e.css && fw === 'vue') {
    const scoped = out.filter(f => f.name.endsWith('.vue')).length === 1 ? ' scoped' : '';
    out[0].text += `\n\n<style${scoped}>\n${e.css}\n</style>`;
  } else if (e.css) {
    const at = out[0].text.lastIndexOf('\nimport ') + 1;
    const end = out[0].text.startsWith('import ') || at ? out[0].text.indexOf(';\n', at) + 2 : 0;
    out[0].text = out[0].text.slice(0, end) + `import './${base}.css';\n` + (end ? '' : '\n') + out[0].text.slice(end);
    out.push({ name: base + '.css', text: e.css });
  }
  if (out.some(f => f.text.includes("'@/api'"))) {
    out.push({ name: js ? 'api.js' : 'api.ts', text: trimBlank(fs.readFileSync(path.join(RESOURCES, 'api.ts'), 'utf8')) });
  }
  return out;
}

module.exports = { RESOURCES, parse, files, names: () => fs.readdirSync(RESOURCES).filter(n => /^\d.*\.txt$/.test(n)).sort() };
