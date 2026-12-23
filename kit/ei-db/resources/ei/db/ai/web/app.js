"use strict";
// Moa AI 쿼리 도우미 화면. 서버(AiWeb)는 이 PC 안(127.0.0.1)에만 있고, 모든 요청에 켤 때 받은 열쇠를 붙인다.

const KEY = window.MOA_KEY;
const PING_MS = 20000;
const SYS_MS = 5000;
const FILE_MAX_BYTES = 512 * 1024;
const TITLE_LEN = 40;
const CONTINUE_QUESTION = "끊긴 곳에서 이어서 써 줘. 앞에서 쓴 글은 되풀이하지 말고 바로 다음 글부터.";
const STORE = "moa-ai.";

const $ = (s) => document.querySelector(s);
const el = (tag, cls, text) => {
  const e = document.createElement(tag);
  if (cls) e.className = cls;
  if (text != null) e.textContent = text;
  return e;
};

const S = {
  state: null, settings: {}, chats: [], chat: null, prompts: [], examples: [], exampleSel: null,
  conns: [], tables: [], picked: new Set(), files: [], images: [], busy: false, ruleWhich: "common", rules: null,
};

// ---------- 서버 ----------

async function api(path, opts = {}) {
  const res = await fetch("/api/" + path, {
    method: opts.method || "GET",
    headers: { "X-Moa-Key": KEY, "Content-Type": "application/json" },
    body: opts.body === undefined ? undefined : JSON.stringify(opts.body),
  });
  const text = await res.text();
  let data = null;
  try { data = text ? JSON.parse(text) : null; } catch (e) { data = { error: text }; }
  if (!res.ok || (data && data.error && !opts.allowError)) throw new Error((data && data.error) || res.statusText);
  return data;
}

function toast(text, bad) {
  const t = $("#toast");
  t.textContent = text;
  t.className = bad ? "bad" : "";
  clearTimeout(toast.timer);
  toast.timer = setTimeout(() => t.classList.add("hidden"), bad ? 6000 : 2500);
}

function fail(e) { toast(e.message || String(e), true); }

// ---------- 대화상자 ----------

function modal(title, body, buttons) {
  return new Promise((resolve) => {
    $("#modal-title").textContent = title;
    const b = $("#modal-body");
    b.replaceChildren(body);
    const bar = $("#modal-buttons");
    bar.replaceChildren();
    const close = (v) => { $("#modal-back").classList.add("hidden"); document.removeEventListener("keydown", key); resolve(v); };
    for (const [label, value, cls] of buttons) {
      const btn = el("button", "btn " + (cls || ""), label);
      btn.onclick = () => close(value);
      bar.append(btn);
    }
    const key = (e) => {
      if (e.key === "Escape") close(null);
      if (e.key === "Enter" && !e.isComposing && e.target.tagName !== "TEXTAREA") { e.preventDefault(); close(buttons[buttons.length - 1][1]); }
    };
    document.addEventListener("keydown", key);
    $("#modal-back").classList.remove("hidden");
    const first = b.querySelector("input, select, textarea");
    if (first) setTimeout(() => first.focus(), 0);
  });
}

async function ask(title, text) {
  return (await modal(title, el("div", "", text), [["취소", false], ["확인", true, "primary"]])) === true;
}

// ---------- 마크다운 · 코드 색칠 ----------

const esc = (s) => s.replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;").replace(/"/g, "&quot;");
const KW = {
  sql: "select from where and or not in is null like between exists as on join left right inner outer full cross group order by having union all minus intersect except distinct insert into values update set delete merge using when then else end case with recursive connect start prior over partition limit offset fetch next rows only asc desc nulls first last create table view index drop alter primary key foreign references default constraint sysdate rownum level dual count sum avg min max nvl coalesce decode to_char to_date cast",
  java: "public private protected static final void class interface enum extends implements return new this super if else for while do switch case default break continue try catch finally throw throws import package int long double float boolean char byte short var record null true false instanceof",
  js: "const let var function return if else for while do switch case default break continue try catch finally throw new class extends import export from as async await this null undefined true false typeof instanceof of in yield",
};
KW.ts = KW.js + " interface type enum implements public private protected readonly";
KW.jsx = KW.js; KW.tsx = KW.ts; KW.vue = KW.js; KW.javascript = KW.js; KW.typescript = KW.ts;
const KW_SETS = {};
for (const k in KW) KW_SETS[k] = new Set(KW[k].split(" "));
const TOKEN = /(--[^\n]*|\/\/[^\n]*|\/\*[\s\S]*?\*\/|<!--[\s\S]*?-->)|('(?:[^'\\\n]|\\.|'')*'?|"(?:[^"\\\n]|\\.)*"?|`(?:[^`\\]|\\.)*`?)|(\b\d+(?:\.\d+)?\b)|([A-Za-z_$][\w$]*)/g;

function highlight(code, lang) {
  const kws = KW_SETS[(lang || "").toLowerCase()] || KW_SETS.sql;
  const sql = !lang || /sql/i.test(lang);
  let out = "", last = 0, m;
  TOKEN.lastIndex = 0;
  while ((m = TOKEN.exec(code))) {
    out += esc(code.slice(last, m.index));
    last = TOKEN.lastIndex;
    const t = m[0];
    if (m[1]) {
      if (!sql && t.startsWith("--")) { out += esc(t.slice(0, 2)); TOKEN.lastIndex = last = m.index + 2; continue; }
      out += '<span class="tok-com">' + esc(t) + "</span>";
    }
    else if (m[2]) out += '<span class="tok-str">' + esc(t) + "</span>";
    else if (m[3]) out += '<span class="tok-num">' + t + "</span>";
    else if (kws.has(sql ? t.toLowerCase() : t)) out += '<span class="tok-kw">' + esc(t) + "</span>";
    else if (code[TOKEN.lastIndex] === "(") out += '<span class="tok-fn">' + esc(t) + "</span>";
    else out += esc(t);
  }
  return out + esc(code.slice(last));
}

function inline(s) {
  const parts = s.split(/(`[^`\n]+`)/);
  return parts.map((p) => {
    if (p.length > 1 && p.startsWith("`") && p.endsWith("`")) return '<code class="inline">' + esc(p.slice(1, -1)) + "</code>";
    return esc(p).replace(/\*\*([^*]+)\*\*/g, "<strong>$1</strong>").replace(/\[([^\]]+)\]\(([^)]+)\)/g, "$1");
  }).join("");
}

function codeBlock(code, lang) {
  return '<div class="code"><div class="code-head"><span class="grow">' + esc(lang || "코드") + "</span>" +
    '<button class="icon-btn" data-act="copy">복사</button><button class="icon-btn" data-act="tosql">SQL 영역으로</button>' +
    '<button class="icon-btn" data-act="toinput">질문에 붙이기</button></div><pre><code>' + highlight(code, lang) + "</code></pre></div>";
}

function md(text) {
  let html = "";
  const lines = text.replace(/\r/g, "").split("\n");
  let i = 0;
  const para = [];
  const flush = () => { if (para.length) { html += "<p>" + para.map(inline).join("<br>") + "</p>"; para.length = 0; } };
  while (i < lines.length) {
    const line = lines[i];
    const fence = line.match(/^\s*```\s*([\w+#.-]*)/);
    if (fence) {
      flush();
      const code = [];
      i++;
      while (i < lines.length && !/^\s*```\s*$/.test(lines[i])) code.push(lines[i++]);
      i++;
      html += codeBlock(code.join("\n"), fence[1]);
      continue;
    }
    if (/^\s*$/.test(line)) { flush(); i++; continue; }
    const h = line.match(/^(#{1,4})\s+(.*)/);
    if (h) { flush(); html += "<h" + h[1].length + ">" + inline(h[2]) + "</h" + h[1].length + ">"; i++; continue; }
    if (/^\s*([-*_])\s*\1\s*\1[\s\1]*$/.test(line)) { flush(); html += "<hr>"; i++; continue; }
    if (/^\s*\|.*\|\s*$/.test(line) && i + 1 < lines.length && /^\s*\|?[\s:|-]+\|?\s*$/.test(lines[i + 1]) && lines[i + 1].includes("-")) {
      flush();
      const cells = (l) => l.trim().replace(/^\||\|$/g, "").split("|").map((c) => inline(c.trim()));
      html += "<table><tr>" + cells(line).map((c) => "<th>" + c + "</th>").join("") + "</tr>";
      i += 2;
      while (i < lines.length && /^\s*\|.*\|\s*$/.test(lines[i])) html += "<tr>" + cells(lines[i++]).map((c) => "<td>" + c + "</td>").join("") + "</tr>";
      html += "</table>";
      continue;
    }
    const li = line.match(/^\s*([-*+]|\d+[.)])\s+(.*)/);
    if (li) {
      flush();
      const ordered = /\d/.test(li[1]);
      html += ordered ? "<ol>" : "<ul>";
      while (i < lines.length) {
        const m = lines[i].match(/^\s*([-*+]|\d+[.)])\s+(.*)/);
        if (!m) break;
        html += "<li>" + inline(m[2]) + "</li>";
        i++;
      }
      html += ordered ? "</ol>" : "</ul>";
      continue;
    }
    if (/^\s*>/.test(line)) { flush(); html += "<blockquote>" + inline(line.replace(/^\s*>\s?/, "")) + "</blockquote>"; i++; continue; }
    para.push(line);
    i++;
  }
  flush();
  return html;
}

// ---------- 화면 틀 ----------

function applyTheme() {
  const dark = S.settings.theme !== "light";
  document.documentElement.dataset.theme = dark ? "dark" : "light";
  $("#theme").textContent = dark ? "밝은 모양" : "어두운 모양";
}

let saveTimer = null;
function saveSettings(now) {
  clearTimeout(saveTimer);
  const go = () => api("settings", { method: "PUT", body: S.settings }).then((st) => { S.state = st; renderState(); }).catch(fail);
  if (now) return go();
  saveTimer = setTimeout(go, 400);
}

function grips() {
  const main = $("#main");
  for (const name of ["side", "right"]) {
    const saved = localStorage.getItem(STORE + name);
    if (saved) main.style.setProperty("--" + name, saved);
  }
  if (localStorage.getItem(STORE + "rightHidden") === "1") main.classList.add("no-right");
  for (const g of document.querySelectorAll(".grip")) {
    g.addEventListener("mousedown", (e) => {
      e.preventDefault();
      const name = g.dataset.grip;
      const box = main.getBoundingClientRect();
      g.classList.add("drag");
      const move = (ev) => {
        let pct = name === "side" ? (ev.clientX - $("#side").getBoundingClientRect().left) / box.width * 100
                                  : (box.right - ev.clientX) / box.width * 100;
        pct = Math.max(10, Math.min(45, pct));
        main.style.setProperty("--" + name, pct.toFixed(1) + "%");
      };
      const up = () => {
        g.classList.remove("drag");
        localStorage.setItem(STORE + name, main.style.getPropertyValue("--" + name));
        document.removeEventListener("mousemove", move);
        document.removeEventListener("mouseup", up);
      };
      document.addEventListener("mousemove", move);
      document.addEventListener("mouseup", up);
    });
  }
  $("#toggle-right").onclick = () => {
    main.classList.toggle("no-right");
    localStorage.setItem(STORE + "rightHidden", main.classList.contains("no-right") ? "1" : "0");
  };
}

function panels() {
  for (const b of document.querySelectorAll("#rail button")) {
    b.onclick = () => {
      for (const x of document.querySelectorAll("#rail button")) x.classList.toggle("on", x === b);
      for (const p of document.querySelectorAll("#side .panel")) p.classList.toggle("hidden", p.id !== "panel-" + b.dataset.panel);
      if (b.dataset.panel === "examples" && !S.examples.length) loadExamples();
      if (b.dataset.panel === "db") loadConns();
    };
  }
  for (const b of document.querySelectorAll(".tabs button")) b.onclick = () => showTab(b.dataset.tab);
}

function showTab(name) {
  for (const x of document.querySelectorAll(".tabs button")) x.classList.toggle("on", x.dataset.tab === name);
  $("#tab-chat").classList.toggle("hidden", name !== "chat");
  $("#tab-sql").classList.toggle("hidden", name !== "sql");
}

// ---------- 모델 · 엔진 · 상태 ----------

function fillModels(select, chosen) {
  const models = S.state.models;
  select.replaceChildren();
  for (const m of models) {
    const o = el("option", "", m.name + "  (" + m.gb.toFixed(1) + " GB" + (m.vision ? " · 그림" : "") + ")");
    o.value = m.name;
    select.append(o);
  }
  if (!models.length) select.append(el("option", "", "models 폴더에 모델이 없습니다"));
  if (chosen && models.some((m) => m.name === chosen)) select.value = chosen;
}

function renderState() {
  const st = S.state;
  const engine = st.engine;
  const pill = $("#engine-state");
  if (S.engineBusy) { pill.className = "pill busy"; pill.textContent = "올리는 중"; }
  else if (engine) { pill.className = "pill on"; pill.textContent = engine.variant; pill.title = engine.model; }
  else { pill.className = "pill off"; pill.textContent = "꺼짐"; pill.title = ""; }
  $("#engine").textContent = engine ? "모델 내리기" : "모델 올리기";
  $("#engine").disabled = !!S.engineBusy || S.busy;
  $("#stat-progress").textContent = st.progress || "";
  const c = st.connected;
  $("#conn-state").textContent = c ? "접속됨 · " + c.name + " · 조회 전용 · 테이블 " + c.tables + "개" : "접속 안 됨";
  $("#conn-state").style.color = c ? "var(--ai)" : "";
  $("#source-state").textContent = st.source ? (st.indexed ? "인덱스 있음: " + st.source : "처음 물을 때 인덱스를 만듭니다: " + st.source) : "소스 폴더를 정하지 않았습니다";
  $("#rule-path").textContent = "";
}

async function loadState() {
  S.state = await api("state");
  S.settings = Object.assign({ theme: "dark", deep: false, withSource: true, temperature: null, compare: false }, S.state.settings || {});
  applyTheme();
  fillModels($("#model"), S.settings.model || (S.state.engine && S.state.engine.model));
  fillModels($("#model2"), S.settings.compareModel);
  $("#compare").checked = !!S.settings.compare;
  $("#model2").classList.toggle("hidden", !S.settings.compare);
  $("#deep").checked = !!S.settings.deep;
  $("#with-source").checked = S.settings.withSource !== false;
  const auto = S.settings.temperature == null;
  $("#temp-auto").checked = auto;
  $("#temp").disabled = auto;
  $("#temp").value = auto ? 0.7 : S.settings.temperature;
  $("#temp-val").textContent = auto ? "자동" : Number(S.settings.temperature).toFixed(2);
  $("#source-dir").value = S.settings.sourceDir || "";
  renderState();
}

function topBar() {
  $("#theme").onclick = () => { S.settings.theme = S.settings.theme === "light" ? "dark" : "light"; applyTheme(); saveSettings(); };
  $("#model").onchange = () => { S.settings.model = $("#model").value; saveSettings(); };
  $("#model2").onchange = () => { S.settings.compareModel = $("#model2").value; saveSettings(); };
  $("#compare").onchange = () => {
    S.settings.compare = $("#compare").checked;
    $("#model2").classList.toggle("hidden", !S.settings.compare);
    if (S.settings.compare && !S.settings.compareModel) S.settings.compareModel = $("#model2").value;
    saveSettings();
  };
  $("#engine").onclick = async () => {
    const on = !!S.state.engine;
    S.engineBusy = !on;
    renderState();
    const poll = setInterval(() => api("state").then((st) => { S.state.progress = st.progress; renderState(); }).catch(() => {}), 1500);
    try {
      S.state = await api(on ? "engine/stop" : "engine/start", { method: "POST", body: { model: $("#model").value } });
      toast(on ? "모델을 내렸습니다." : "모델을 올렸습니다.");
    }
    catch (e) { fail(e); }
    finally { clearInterval(poll); S.engineBusy = false; S.state = await api("state").catch(() => S.state); renderState(); }
  };
}

async function sysLoop() {
  try {
    const s = await api("sys");
    const gb = (b) => (b / 1024 / 1024 / 1024).toFixed(1);
    let t = "";
    if (s.ramTotal) t += "메모리 " + gb(s.ramUsed) + " / " + gb(s.ramTotal) + " GB";
    if (s.cpu != null && s.cpu >= 0) t += " · CPU " + Math.round(s.cpu * 100) + "%";
    if (s.gpu) t += " · 그래픽 카드 " + (s.gpu.used / 1024).toFixed(1) + " / " + (s.gpu.total / 1024).toFixed(1) + " GB · " + Math.round(s.gpu.util) + "%";
    $("#sys").textContent = t;
  } catch (e) { /* 다음에 다시 */ }
}

// ---------- 대화 목록 ----------

async function loadChats() {
  S.chats = await api("chats");
  renderChats();
}

function renderChats() {
  const q = $("#chat-filter").value.trim().toLowerCase();
  const list = $("#chat-list");
  list.replaceChildren();
  for (const c of S.chats) {
    if (q && !(c.title || "").toLowerCase().includes(q)) continue;
    const li = el("li", S.chat && S.chat.id === c.id ? "on" : "");
    li.append(el("span", "name", c.title || "(제목 없음)"));
    const acts = el("span", "acts");
    const ren = el("button", "icon-btn", "이름");
    ren.title = "이름 바꾸기";
    ren.onclick = (e) => { e.stopPropagation(); renameChat(c.id); };
    const del = el("button", "icon-btn", "삭제");
    del.onclick = (e) => { e.stopPropagation(); deleteChat(c.id, c.title); };
    acts.append(ren, del);
    li.append(acts);
    li.onclick = () => openChat(c.id);
    list.append(li);
  }
  if (!list.children.length) list.append(el("li", "dim small", S.chats.length ? "맞는 대화가 없습니다" : "아직 대화가 없습니다"));
}

function newChat() {
  if (S.busy) return toast("답을 받는 중입니다. 멈춘 뒤 바꾸세요.", true);
  S.chat = { id: Date.now().toString(36) + "-" + Math.random().toString(36).slice(2, 8), title: "", created: Date.now(), updated: Date.now(), messages: [] };
  renderChat();
  renderChats();
  showTab("chat");
  $("#input").focus();
}

async function openChat(id) {
  if (S.busy) return toast("답을 받는 중입니다. 멈춘 뒤 바꾸세요.", true);
  try {
    S.chat = await api("chat?id=" + encodeURIComponent(id));
    renderChat();
    renderChats();
    showTab("chat");
  } catch (e) { fail(e); }
}

async function saveChat() {
  if (!S.chat || !S.chat.messages.length) return;
  S.chat.updated = Date.now();
  await api("chat", { method: "PUT", body: S.chat }).catch(fail);
  await loadChats().catch(() => {});
}

async function renameChat(id) {
  const c = S.chats.find((x) => x.id === id);
  const input = el("input", "field");
  input.value = (c && c.title) || "";
  const ok = await modal("대화 이름 바꾸기", input, [["취소", false], ["바꾸기", true, "primary"]]);
  if (!ok) return;
  try {
    const chat = S.chat && S.chat.id === id ? S.chat : await api("chat?id=" + encodeURIComponent(id));
    chat.title = input.value.trim() || chat.title;
    await api("chat", { method: "PUT", body: chat });
    if (S.chat && S.chat.id === id) S.chat.title = chat.title;
    await loadChats();
    $("#chat-title").textContent = S.chat ? S.chat.title : "";
  } catch (e) { fail(e); }
}

async function deleteChat(id, title) {
  if (!(await ask("대화 삭제", "「" + (title || "제목 없음") + "」 대화를 삭제할까요? 되돌릴 수 없습니다."))) return;
  try {
    await api("chat?id=" + encodeURIComponent(id), { method: "DELETE" });
    if (S.chat && S.chat.id === id) newChat();
    await loadChats();
  } catch (e) { fail(e); }
}

// ---------- 대화 그리기 ----------

function renderChat() {
  const box = $("#messages");
  box.replaceChildren();
  $("#chat-title").textContent = S.chat ? S.chat.title : "";
  if (!S.chat || !S.chat.messages.length) {
    box.append(el("div", "empty", "질문을 쓰고 Enter 로 보냅니다. 줄바꿈은 Shift+Enter, 질문 틀은 「/」, 소스 파일 붙이기는 「#」, 그림은 붙여 넣기(Ctrl+V)나 끌어 놓기."));
    return;
  }
  S.chat.messages.forEach((m, i) => box.append(messageEl(m, i)));
  box.scrollTop = box.scrollHeight;
}

function answerBody(a) {
  const wrap = el("div");
  if (a.status) wrap.append(el("div", "status", a.status));
  if (a.note) wrap.append(el("div", "sources", a.note));
  if (a.sources) wrap.append(el("div", "sources", "찾아 보낸 소스: " + a.sources));
  if (a.think) {
    const d = el("details", "think");
    d.append(el("summary", "", a.content ? "생각한 글 보기" : "생각 중…"), el("div", "", a.think));
    wrap.append(d);
  }
  const body = el("div", "md");
  body.innerHTML = md(a.content || "");
  wrap.append(body);
  if (a.error) wrap.append(el("div", "error", a.error));
  if (a.stats) wrap.append(el("div", "meta", a.stats));
  return wrap;
}

function messageEl(m, i) {
  const last = i === S.chat.messages.length - 1;
  const div = el("div", "msg " + (m.role === "user" ? "user" : "ai"));
  const who = el("div", "who", m.role === "user" ? "나" : "AI");
  if (m.role !== "user" && m.model && !m.compare) who.append(el("span", "dim small", m.model));
  div.append(who);
  if (m.role === "user") {
    div.append(el("div", "body", m.content));
    const at = el("div", "attach");
    for (const t of m.tables || []) at.append(el("span", "chip", "테이블 " + t));
    for (const f of m.files || []) at.append(el("span", "chip", "파일 " + f));
    for (const img of m.images || []) { const im = el("img"); im.src = img; at.append(im); }
    if (at.children.length) div.append(at);
    return div;
  }
  if (m.compare) {
    const grid = el("div", "compare");
    for (const a of m.compare) {
      const col = el("div");
      col.append(el("div", "model-name", a.model || ""), answerBody(a));
      grid.append(col);
    }
    div.append(grid);
  }
  else div.append(answerBody(m));
  const meta = el("div", "meta");
  const copy = el("button", "icon-btn", "복사");
  copy.onclick = () => copyText(m.compare ? m.compare.map((a) => "[" + a.model + "]\n" + a.content).join("\n\n") : m.content);
  meta.append(copy);
  if (last && !S.busy) {
    const again = el("button", "icon-btn", "다시 답하기");
    again.onclick = regenerate;
    meta.append(again);
    if (!m.compare) {
      const cont = el("button", "icon-btn", "이어서");
      cont.title = "답이 끊겼을 때 이어서 쓰게 합니다";
      cont.onclick = continueAnswer;
      meta.append(cont);
    }
  }
  div.append(meta);
  return div;
}

function copyText(t) {
  navigator.clipboard.writeText(t).then(() => toast("복사했습니다."), () => {
    const ta = el("textarea");
    ta.value = t;
    document.body.append(ta);
    ta.select();
    document.execCommand("copy");
    ta.remove();
    toast("복사했습니다.");
  });
}

$("#messages") && $("#messages").addEventListener("click", (e) => {
  const b = e.target.closest("button[data-act]");
  if (!b) return;
  const code = b.closest(".code").querySelector("code").textContent;
  if (b.dataset.act === "copy") copyText(code);
  if (b.dataset.act === "tosql") { $("#sql").value = code; showTab("sql"); $("#sql").focus(); }
  if (b.dataset.act === "toinput") { const i = $("#input"); i.value += (i.value ? "\n" : "") + "```\n" + code + "\n```\n"; autoGrow(); i.focus(); }
});

// ---------- 보내기 ----------

function historyOf(messages) {
  const out = [];
  for (const m of messages) {
    if (m.role === "user") out.push({ role: "user", content: m.content });
    else {
      const text = m.compare ? (m.compare[0] && m.compare[0].content) || "" : m.content || "";
      if (text) out.push({ role: "assistant", content: text });
    }
  }
  return out;
}

function setBusy(b) {
  S.busy = b;
  $("#send").textContent = b ? "멈춤" : "보내기";
  $("#send").classList.toggle("primary", !b);
  $("#send").classList.toggle("danger", b);
  renderState();
}

/** 한 모델에 묻고 a(답 칸)를 채운다. 화면은 조각마다 다시 그린다. */
async function stream(a, payload, redraw) {
  const res = await fetch("/api/chat", { method: "POST", headers: { "X-Moa-Key": KEY, "Content-Type": "application/json" }, body: JSON.stringify(payload) });
  if (!res.ok) { const t = await res.text(); let m = t; try { m = JSON.parse(t).error; } catch (e) { /* 글 그대로 */ } throw new Error(m); }
  const reader = res.body.getReader();
  const dec = new TextDecoder();
  let buf = "", timings = null, pending = false;
  const draw = () => { if (!pending) { pending = true; requestAnimationFrame(() => { pending = false; redraw(); }); } };
  for (;;) {
    const { value, done } = await reader.read();
    if (done) break;
    buf += dec.decode(value, { stream: true });
    let nl;
    while ((nl = buf.indexOf("\n")) >= 0) {
      const line = buf.slice(0, nl);
      buf = buf.slice(nl + 1);
      if (!line.trim()) continue;
      const ev = JSON.parse(line);
      if (ev.type === "status") a.status = ev.text;
      else if (ev.type === "sources") a.sources = ev.text;
      else if (ev.type === "note") a.note = ev.text;
      else if (ev.type === "think") { a.status = ""; a.think = (a.think || "") + ev.text; }
      else if (ev.type === "text") { a.status = ""; a.content = (a.content || "") + ev.text; }
      else if (ev.type === "timings") { timings = ev.timings; a.model = ev.model; a.variant = ev.variant; }
      else if (ev.type === "error") { a.status = ""; a.error = ev.text; }
      else if (ev.type === "done") {
        a.status = ev.stopped ? "멈췄습니다." : "";
        a.stats = statsText(ev, timings, a.variant);
        $("#stat-answer").textContent = a.stats;
      }
      draw();
    }
  }
  redraw();
}

function statsText(done, t, variant) {
  const parts = [];
  if (done.firstMs >= 0) parts.push("첫 토큰까지 " + (done.firstMs / 1000).toFixed(1) + "초");
  parts.push("전체 " + (done.totalMs / 1000).toFixed(1) + "초");
  if (t) {
    if (t.predicted_per_second) parts.push("속도 " + t.predicted_per_second.toFixed(1) + " 조각/초");
    if (t.predicted_n != null) parts.push("만든 " + t.predicted_n + " 조각");
    const used = (t.prompt_n || 0) + (t.cache_n || 0) + (t.predicted_n || 0);
    if (used && S.state) parts.push("컨텍스트 " + used.toLocaleString() + " / " + S.state.context.toLocaleString());
  }
  if (variant) parts.push(variant);
  return parts.join(" · ");
}

function basePayload(question, history, model) {
  return {
    id: S.chat.id + "-" + model, question, history, model,
    deep: !!S.settings.deep, temperature: S.settings.temperature == null ? null : Number(S.settings.temperature),
    withSource: S.settings.withSource !== false, tables: [...S.picked],
  };
}

async function runAnswer(userMsg, history, target) {
  const models = S.settings.compare ? [$("#model").value, $("#model2").value] : [$("#model").value];
  const redraw = () => {
    const box = $("#messages");
    const idx = S.chat.messages.indexOf(target);
    const old = box.children[idx];
    const nu = messageEl(target, idx);
    if (old) old.replaceWith(nu); else box.append(nu);
    box.scrollTop = box.scrollHeight;
  };
  setBusy(true);
  try {
    if (S.settings.compare) {
      target.compare = models.map((m) => ({ model: m, content: "" }));
      for (let k = 0; k < models.length; k++) {
        const payload = Object.assign(basePayload(userMsg.content, history, models[k]), { files: userMsg.fileData || [], images: userMsg.images || [] });
        S.currentId = payload.id;
        await stream(target.compare[k], payload, redraw);
        if (target.compare[k].status === "멈췄습니다.") break;
      }
    }
    else {
      target.model = models[0];
      const payload = Object.assign(basePayload(userMsg.content, history, models[0]), { files: userMsg.fileData || [], images: userMsg.images || [] });
      S.currentId = payload.id;
      await stream(target, payload, redraw);
    }
  }
  catch (e) { target.error = e.message; }
  finally {
    setBusy(false);
    redraw();
    renderChat();
    await saveChat();
    S.state = await api("state").catch(() => S.state);
    renderState();
  }
}

async function send() {
  if (S.busy) {
    api("stop", { method: "POST", body: { id: S.currentId } }).catch(fail);
    return;
  }
  const text = $("#input").value.trim();
  if (!text && !S.images.length) return;
  if (!S.state.models.length) return toast("models 폴더에 모델이 없습니다.", true);
  if (!S.chat) newChat();
  const history = historyOf(S.chat.messages);
  const user = { role: "user", content: text || "이 그림을 설명해 줘.", tables: [...S.picked], files: S.files.map((f) => f.name),
                 fileData: S.files.map((f) => ({ name: f.name, text: f.text })), images: S.images.slice() };
  if (!S.chat.title) S.chat.title = user.content.split("\n")[0].slice(0, TITLE_LEN);
  const ai = { role: "assistant", content: "" };
  S.chat.messages.push(user, ai);
  $("#input").value = "";
  S.files = [];
  S.images = [];
  renderChips();
  autoGrow();
  renderChat();
  await runAnswer(user, history, ai);
}

async function regenerate() {
  const ms = S.chat.messages;
  if (ms.length < 2 || S.busy) return;
  const user = ms[ms.length - 2];
  ms.pop();
  const ai = { role: "assistant", content: "" };
  ms.push(ai);
  renderChat();
  await runAnswer(user, historyOf(ms.slice(0, -2)), ai);
}

async function continueAnswer() {
  const ms = S.chat.messages;
  const ai = ms[ms.length - 1];
  if (S.busy || !ai || ai.role === "user") return;
  const history = historyOf(ms);
  const piece = { role: "assistant", content: "" };
  const before = ai.content || "";
  setBusy(true);
  const redraw = () => {
    ai.content = before + piece.content;
    ai.think = piece.think;
    ai.status = piece.status;
    ai.stats = piece.stats || ai.stats;
    if (piece.error) ai.error = piece.error;
    const box = $("#messages");
    const old = box.children[ms.length - 1];
    if (old) old.replaceWith(messageEl(ai, ms.length - 1));
    box.scrollTop = box.scrollHeight;
  };
  try {
    const payload = basePayload(CONTINUE_QUESTION, history, ai.model || $("#model").value);
    payload.withSource = false;
    payload.tables = [];
    S.currentId = payload.id;
    await stream(piece, payload, redraw);
  }
  catch (e) { ai.error = e.message; }
  finally { setBusy(false); renderChat(); await saveChat(); }
}

// ---------- 입력 칸: 질문 틀 · 파일 · 그림 ----------

function autoGrow() {
  const i = $("#input");
  i.style.height = "auto";
  i.style.height = Math.min(i.scrollHeight + 2, window.innerHeight * 0.4) + "px";
}

function renderChips() {
  const box = $("#chips");
  box.replaceChildren();
  for (const t of S.picked) box.append(chip("테이블 " + t, () => { S.picked.delete(t); renderChips(); renderTables(); }));
  S.files.forEach((f, k) => box.append(chip("파일 " + f.name, () => { S.files.splice(k, 1); renderChips(); })));
  S.images.forEach((src, k) => {
    const c = chip("그림", () => { S.images.splice(k, 1); renderChips(); });
    const im = el("img");
    im.src = src;
    c.prepend(im);
    box.append(c);
  });
}

function chip(label, remove) {
  const c = el("span", "chip");
  c.append(el("span", "", label));
  const x = el("button", "icon-btn", "×");
  x.title = "빼기";
  x.onclick = remove;
  c.append(x);
  return c;
}

const popup = { items: [], index: 0, pick: null };

function showPopup(items, pick, empty) {
  const p = $("#popup");
  popup.items = items;
  popup.index = 0;
  popup.pick = pick;
  p.replaceChildren();
  if (!items.length) {
    if (!empty) return hidePopup();
    p.append(el("div", "dim", empty));
  }
  items.forEach((it, k) => {
    const d = el("div", k === 0 ? "on" : "", it.label);
    d.title = it.title || "";
    d.onmousedown = (e) => { e.preventDefault(); pick(it); hidePopup(); };
    p.append(d);
  });
  const r = $("#input").getBoundingClientRect();
  p.style.left = r.left + "px";
  p.style.bottom = (window.innerHeight - r.top + 6) + "px";
  p.classList.remove("hidden");
}

function hidePopup() { $("#popup").classList.add("hidden"); popup.items = []; }

function movePopup(d) {
  if (!popup.items.length) return;
  popup.index = (popup.index + d + popup.items.length) % popup.items.length;
  [...$("#popup").children].forEach((c, k) => c.classList.toggle("on", k === popup.index));
  $("#popup").children[popup.index].scrollIntoView({ block: "nearest" });
}

let fileTimer = null;
function onInput() {
  autoGrow();
  const i = $("#input");
  const before = i.value.slice(0, i.selectionStart);
  const slash = i.value.match(/^\/(\S*)$/);
  if (slash) {
    const q = slash[1].toLowerCase();
    const items = S.prompts.filter((p) => p.name.toLowerCase().includes(q)).map((p) => ({ label: "/" + p.name + "  " + p.text.split("\n")[0], p }));
    return showPopup(items, (it) => { i.value = it.p.text; autoGrow(); i.focus(); }, "맞는 질문 템플릿이 없습니다(설정 영역에서 추가)");
  }
  const hash = before.match(/(^|\s)#([^\s#]*)$/);
  if (hash) {
    clearTimeout(fileTimer);
    fileTimer = setTimeout(async () => {
      try {
        const r = await api("files?q=" + encodeURIComponent(hash[2]), { allowError: true });
        if (r.error) return showPopup([], null, r.error);
        if (r.building) return showPopup([], null, "소스 인덱스를 만드는 중입니다. 잠시 뒤 다시 # 를 치세요.");
        if (!S.state.indexed) { S.state.indexed = true; renderState(); }
        showPopup(r.names.map((n) => ({ label: n, n })), (it) => attachSourceFile(it.n, hash[0].length - hash[1].length), "맞는 파일이 없습니다");
      } catch (e) { fail(e); }
    }, 200);
    return;
  }
  hidePopup();
}

async function attachSourceFile(path, tokenLen) {
  const i = $("#input");
  const pos = i.selectionStart;
  i.value = i.value.slice(0, pos - tokenLen) + i.value.slice(pos);
  try {
    const f = await api("file?path=" + encodeURIComponent(path));
    S.files.push({ name: f.name, text: f.text });
    renderChips();
  } catch (e) { fail(e); }
  i.focus();
}

function readFile(file) {
  return new Promise((resolve, reject) => {
    const r = new FileReader();
    r.onload = () => resolve(r.result);
    r.onerror = () => reject(r.error);
    if (file.type.startsWith("image/")) r.readAsDataURL(file); else r.readAsText(file);
  });
}

async function addFiles(list) {
  for (const f of list) {
    if (f.type.startsWith("image/")) { S.images.push(await readFile(f)); continue; }
    if (f.size > FILE_MAX_BYTES) { toast(f.name + " 은 너무 큽니다(512 KB 까지).", true); continue; }
    S.files.push({ name: f.name, text: await readFile(f) });
  }
  renderChips();
}

function composer() {
  const i = $("#input");
  i.addEventListener("input", onInput);
  i.addEventListener("keydown", (e) => {
    if (e.isComposing || e.keyCode === 229) return;
    if (popup.items.length && !$("#popup").classList.contains("hidden")) {
      if (e.key === "ArrowDown") { e.preventDefault(); return movePopup(1); }
      if (e.key === "ArrowUp") { e.preventDefault(); return movePopup(-1); }
      if (e.key === "Enter" || e.key === "Tab") { e.preventDefault(); const it = popup.items[popup.index]; hidePopup(); return popup.pick(it); }
      if (e.key === "Escape") return hidePopup();
    }
    if (e.key === "Enter" && !e.shiftKey) { e.preventDefault(); send(); }
  });
  i.addEventListener("blur", () => setTimeout(hidePopup, 150));
  i.addEventListener("paste", (e) => {
    const files = [...(e.clipboardData && e.clipboardData.files || [])].filter((f) => f.type.startsWith("image/"));
    if (files.length) { e.preventDefault(); addFiles(files); }
  });
  const center = $("#tab-chat");
  center.addEventListener("dragover", (e) => e.preventDefault());
  center.addEventListener("drop", (e) => { e.preventDefault(); addFiles([...e.dataTransfer.files]); });
  $("#send").onclick = send;
  $("#new-chat").onclick = newChat;
  $("#chat-filter").oninput = renderChats;
}

// ---------- 설정 칸 ----------

function settingsPanel() {
  $("#deep").onchange = () => { S.settings.deep = $("#deep").checked; saveSettings(); };
  $("#with-source").onchange = () => { S.settings.withSource = $("#with-source").checked; saveSettings(); };
  $("#temp-auto").onchange = () => {
    const auto = $("#temp-auto").checked;
    S.settings.temperature = auto ? null : Number($("#temp").value);
    $("#temp").disabled = auto;
    $("#temp-val").textContent = auto ? "자동" : Number($("#temp").value).toFixed(2);
    saveSettings();
  };
  $("#temp").oninput = () => { $("#temp-val").textContent = Number($("#temp").value).toFixed(2); S.settings.temperature = Number($("#temp").value); saveSettings(); };
  $("#source-apply").onclick = async () => {
    S.settings.sourceDir = $("#source-dir").value.trim();
    try { S.state = await api("settings", { method: "PUT", body: S.settings }); renderState(); loadRules(); toast("소스 폴더를 정했습니다."); }
    catch (e) { fail(e); }
  };
  for (const b of document.querySelectorAll(".seg button")) {
    b.onclick = () => { S.ruleWhich = b.dataset.rule; renderRules(); };
  }
  $("#rule-save").onclick = async () => {
    try {
      S.rules = await api("rules", { method: "PUT", body: { which: S.ruleWhich, text: $("#rule-text").value } });
      renderRules();
      toast("규칙을 저장했습니다. 다음 질문부터 같이 보냅니다.");
    } catch (e) { fail(e); }
  };
  $("#prompt-add").onclick = () => { S.prompts.push({ name: "새 틀", text: "" }); renderPrompts(); savePrompts(); };
}

async function loadRules() {
  try { S.rules = await api("rules"); renderRules(); } catch (e) { fail(e); }
}

function renderRules() {
  for (const b of document.querySelectorAll(".seg button")) b.classList.toggle("on", b.dataset.rule === S.ruleWhich);
  const r = S.rules && S.rules[S.ruleWhich];
  $("#rule-text").disabled = !r;
  $("#rule-save").disabled = !r;
  $("#rule-text").value = r ? r.text : "";
  $("#rule-path").textContent = r ? r.path : "소스 폴더를 정하면 그 폴더의 규칙 파일을 씁니다.";
}

async function loadPrompts() {
  try { S.prompts = await api("prompts"); renderPrompts(); } catch (e) { fail(e); }
}

let promptTimer = null;
function savePrompts() {
  clearTimeout(promptTimer);
  promptTimer = setTimeout(() => api("prompts", { method: "PUT", body: S.prompts }).catch(fail), 500);
}

function renderPrompts() {
  const list = $("#prompt-list");
  list.replaceChildren();
  S.prompts.forEach((p, k) => {
    const li = el("li");
    const row = el("div", "row");
    const name = el("input", "field");
    name.value = p.name;
    name.oninput = () => { p.name = name.value.trim(); savePrompts(); };
    const del = el("button", "icon-btn", "삭제");
    del.onclick = () => { S.prompts.splice(k, 1); renderPrompts(); savePrompts(); };
    row.append(el("span", "dim", "/"), name, del);
    const text = el("textarea", "mono");
    text.value = p.text;
    text.oninput = () => { p.text = text.value; savePrompts(); };
    li.append(row, text);
    list.append(li);
  });
}

// ---------- DB ----------

async function loadConns() {
  try { S.conns = await api("conns"); renderConns(); } catch (e) { fail(e); }
}

function renderConns() {
  const sel = $("#conn");
  const keep = sel.value;
  sel.replaceChildren();
  for (const c of S.conns) {
    const kind = S.state.kinds.find((k) => k.id === c.kind);
    const o = el("option", "", c.name + "  ·  " + (kind ? kind.label : c.kind) + " " + c.host);
    o.value = c.id;
    sel.append(o);
  }
  if (!S.conns.length) sel.append(el("option", "", "「추가」로 접속을 만드세요"));
  if (keep && S.conns.some((c) => c.id === keep)) sel.value = keep;
}

async function editConn(existing) {
  const c = Object.assign({ id: "", name: "", kind: "ORACLE", host: "localhost", port: 1521, service: "", sid: false, user: "", schema: "" }, existing || {});
  const form = el("div", "form");
  const f = {};
  const add = (label, input) => { form.append(el("label", "", label), input); return input; };
  f.name = add("이름", Object.assign(el("input", "field"), { value: c.name }));
  f.kind = add("DB 종류", el("select"));
  for (const k of S.state.kinds) { const o = el("option", "", k.label); o.value = k.id; f.kind.append(o); }
  f.kind.value = c.kind;
  f.host = add("서버", Object.assign(el("input", "field"), { value: c.host }));
  f.port = add("포트", Object.assign(el("input", "field"), { value: c.port, type: "number" }));
  f.service = add("서비스 이름 · DB 이름", Object.assign(el("input", "field"), { value: c.service }));
  const sidLabel = el("label", "", "");
  const sidBox = el("label", "toggle");
  f.sid = Object.assign(el("input"), { type: "checkbox", checked: c.sid });
  sidBox.append(f.sid, document.createTextNode(" Oracle SID 로 접속"));
  form.append(sidLabel, sidBox);
  f.user = add("사용자", Object.assign(el("input", "field"), { value: c.user }));
  f.schema = add("스키마 (비우면 기본)", Object.assign(el("input", "field"), { value: c.schema }));
  const sync = () => { const oracle = f.kind.value === "ORACLE"; sidLabel.classList.toggle("hidden", !oracle); sidBox.classList.toggle("hidden", !oracle); };
  f.kind.onchange = () => { const k = S.state.kinds.find((x) => x.id === f.kind.value); if (k) f.port.value = k.port; sync(); };
  sync();
  const ok = await modal(existing ? "접속 수정" : "접속 추가", form, [["취소", false], [existing ? "저장" : "추가", true, "primary"]]);
  if (!ok) return;
  const next = { id: c.id, name: f.name.value.trim(), kind: f.kind.value, host: f.host.value.trim(), port: Number(f.port.value),
                 service: f.service.value.trim(), sid: f.sid.checked && f.kind.value === "ORACLE", user: f.user.value.trim(), schema: f.schema.value.trim() };
  const list = existing ? S.conns.map((x) => (x.id === c.id ? next : x)) : [...S.conns, next];
  try { S.conns = await api("conns", { method: "PUT", body: list }); renderConns(); if (!existing) $("#conn").value = S.conns[S.conns.length - 1].id; }
  catch (e) { fail(e); }
}

async function connect() {
  const c = S.conns.find((x) => x.id === $("#conn").value);
  if (!c) return toast("「추가」로 접속을 먼저 만드세요.", true);
  const kind = S.state.kinds.find((k) => k.id === c.kind);
  const body = el("div", "form");
  const pw = Object.assign(el("input", "field"), { type: "password", placeholder: "저장하지 않음" });
  body.append(el("span", "dim", "서버"), el("span", "", (kind ? kind.label : c.kind) + " · " + c.host + ":" + c.port + "/" + c.service + " · " + c.user),
              el("label", "", "비밀번호"), pw);
  if (!(await modal(c.name + " 에 접속", body, [["취소", false], ["접속", true, "primary"]]))) return;
  $("#conn-state").textContent = c.name + " 에 접속하는 중…";
  try {
    S.state = await api("connect", { method: "POST", body: { id: c.id, password: pw.value } });
    S.picked.clear();
    S.examples = [];
    await loadTables();
    renderState();
    renderChips();
    toast(c.name + " 에 접속했습니다(조회 전용).");
  } catch (e) { renderState(); fail(e); }
}

async function loadTables() {
  S.tables = await api("tables");
  S.open = new Map();
  renderTables();
}

function renderTables() {
  const q = $("#table-filter").value.trim().toLowerCase();
  const list = $("#table-list");
  list.replaceChildren();
  let shown = 0;
  for (const t of S.tables) {
    if (q && !t.name.toLowerCase().includes(q) && !(t.comment || "").toLowerCase().includes(q)) continue;
    if (++shown > 2000) { list.append(el("li", "dim small", "더 있습니다. 검색 필드로 거르세요.")); break; }
    const li = el("li");
    const arrow = el("span", "arrow", S.open && S.open.has(t.name) ? "▾" : "▸");
    const box = Object.assign(el("input"), { type: "checkbox", checked: S.picked.has(t.name), title: "질문에 칼럼을 같이 보냄" });
    box.onclick = (e) => { e.stopPropagation(); if (box.checked) S.picked.add(t.name); else S.picked.delete(t.name); renderChips(); pickedInfo(); };
    const name = el("span", "name");
    name.append(document.createTextNode(t.name + "  "), el("span", "dim small", t.comment || ""));
    li.append(arrow, box, name);
    li.onclick = () => toggleTable(t.name);
    list.append(li);
    if (S.open && S.open.has(t.name)) {
      const cols = el("ul", "cols");
      for (const c of S.open.get(t.name)) {
        const ci = el("li");
        ci.append(el("span", c.pk ? "key" : "", c.name + (c.pk ? " 키" : "")), el("span", "dim small", c.type + (c.comment ? "  " + c.comment : "")));
        cols.append(ci);
      }
      list.append(cols);
    }
  }
  if (!S.tables.length) list.append(el("li", "dim small", S.state.connected ? "테이블이 없습니다" : "접속하면 테이블이 나옵니다"));
  pickedInfo();
}

function pickedInfo() {
  $("#picked-info").textContent = S.picked.size ? "고른 테이블 " + S.picked.size + "개 — 질문에 칼럼을 같이 보냅니다" : "테이블을 체크하면 질문에 칼럼을 같이 보냅니다";
}

async function toggleTable(name) {
  if (S.open.has(name)) { S.open.delete(name); return renderTables(); }
  try { S.open.set(name, await api("columns?t=" + encodeURIComponent(name))); renderTables(); } catch (e) { fail(e); }
}

function dbPanel() {
  $("#connect").onclick = connect;
  $("#conn-add").onclick = () => editConn(null);
  $("#conn-edit").onclick = () => { const c = S.conns.find((x) => x.id === $("#conn").value); if (c) editConn(c); };
  $("#conn-del").onclick = async () => {
    const c = S.conns.find((x) => x.id === $("#conn").value);
    if (!c || !(await ask("접속 삭제", "「" + c.name + "」 접속을 삭제할까요?"))) return;
    try { S.conns = await api("conns", { method: "PUT", body: S.conns.filter((x) => x.id !== c.id) }); renderConns(); } catch (e) { fail(e); }
  };
  $("#table-filter").oninput = renderTables;
  $("#picked-clear").onclick = () => { S.picked.clear(); renderTables(); renderChips(); };
}

// ---------- 예제 ----------

async function loadExamples() {
  try { S.examples = await api("examples"); renderExamples(); } catch (e) { fail(e); }
}

function renderExamples() {
  const q = $("#example-filter").value.trim().toLowerCase().split(/\s+/).filter(Boolean);
  const list = $("#example-list");
  list.replaceChildren();
  let n = 0;
  for (const e of S.examples) {
    const hay = (e.group + " " + e.title + " " + e.description).toLowerCase();
    if (q.some((w) => !hay.includes(w))) continue;
    n++;
    const li = el("li", S.exampleSel === e.i ? "on" : "");
    const name = el("span", "name");
    name.append(document.createTextNode(e.title + "  "), el("span", "group", e.group));
    li.append(name);
    li.onclick = () => { S.exampleSel = e.i; showExample(e); renderExamples(); };
    list.append(li);
  }
  $("#example-count").textContent = n + " / " + S.examples.length;
}

function showExample(e) {
  $("#example-view").classList.remove("hidden");
  $("#example-desc").textContent = e.description;
  $("#example-sql").innerHTML = highlight(e.sql, "sql");
}

function examplePanel() {
  $("#example-filter").oninput = renderExamples;
  $("#example-to-sql").onclick = () => {
    const e = S.examples.find((x) => x.i === S.exampleSel);
    if (e) { $("#sql").value = e.sql; showTab("sql"); }
  };
  $("#example-map").onclick = async () => {
    const e = S.examples.find((x) => x.i === S.exampleSel);
    if (!e) return;
    if (!S.picked.size) return toast("DB 영역에서 내 테이블을 하나 이상 체크하세요.", true);
    const b = $("#example-map");
    b.disabled = true;
    b.textContent = "AI 가 맞추는 중…";
    try {
      const r = await api("map", { method: "POST", body: { index: e.i, tables: [...S.picked], model: $("#model").value } });
      $("#sql").value = r.sql;
      showTab("sql");
      const applied = Object.entries(r.applied).map(([a, b2]) => a + " → " + b2).join(", ");
      const skipped = Object.entries(r.skipped).map(([a, b2]) => a + " → " + b2).join(", ");
      $("#run-info").textContent = (applied ? "바꾼 이름: " + applied : "AI 가 맞는 이름을 고르지 못했습니다.") + (skipped ? " · 내 테이블에 없어 안 바꾼 것: " + skipped : "");
    } catch (err) { fail(err); }
    finally { b.disabled = false; b.textContent = "내 테이블로 맞추기"; }
  };
}

// ---------- SQL 실행 ----------

async function runSql() {
  const ta = $("#sql");
  const text = ta.selectionStart !== ta.selectionEnd ? ta.value.slice(ta.selectionStart, ta.selectionEnd) : ta.value;
  if (!text.trim()) return;
  $("#run-info").textContent = "실행 중…";
  try {
    const r = await api("run", { method: "POST", body: { sql: text } });
    const table = el("table");
    const head = el("tr");
    for (const h of r.heads) head.append(el("th", "", h));
    table.append(head);
    for (const row of r.rows) {
      const tr = el("tr");
      for (const v of row) tr.append(el("td", v == null ? "null" : "", v == null ? "(null)" : v));
      table.append(tr);
    }
    $("#result").replaceChildren(table);
    $("#run-info").textContent = r.rows.length + "줄" + (r.more ? " (앞 1,000줄만)" : "") + " · " + r.ms + "ms";
  } catch (e) { $("#run-info").textContent = "실패"; fail(e); }
}

function sqlTab() {
  $("#run").onclick = runSql;
  $("#sql").addEventListener("keydown", (e) => { if (e.key === "Enter" && e.ctrlKey) { e.preventDefault(); runSql(); } });
}

// ---------- 시작 ----------

async function boot() {
  grips();
  panels();
  topBar();
  composer();
  settingsPanel();
  dbPanel();
  examplePanel();
  sqlTab();
  try {
    await loadState();
    await Promise.all([loadChats(), loadPrompts(), loadRules(), loadConns()]);
    if (S.state.connected) await loadTables();
  } catch (e) { fail(e); }
  newChat();
  sysLoop();
  setInterval(sysLoop, SYS_MS);
  const ping = () => api("ping", { method: "POST", body: {} }).catch(() => {});
  ping();
  setInterval(ping, PING_MS);
}

boot();
