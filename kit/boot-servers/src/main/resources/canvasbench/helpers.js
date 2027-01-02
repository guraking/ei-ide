//# head
const canvas = document.getElementById('canvas');
const ctx = canvas.getContext('2d');
let width = 0;
let height = 0;

//# random
function random(min, max) {
  return min + Math.random() * (max - min);
}

//# clear
function clear(color) {
  ctx.fillStyle = color;
  ctx.fillRect(0, 0, width, height);
}

//# line
function line(x1, y1, x2, y2, color, thick = 1) {
  ctx.strokeStyle = color;
  ctx.lineWidth = thick;
  ctx.beginPath();
  ctx.moveTo(x1, y1);
  ctx.lineTo(x2, y2);
  ctx.stroke();
}

//# dot
function dot(x, y, radius, color) {
  ctx.fillStyle = color;
  ctx.beginPath();
  ctx.arc(x, y, Math.max(0, radius), 0, Math.PI * 2);
  ctx.fill();
}

//# box
function box(x, y, w, h, color, round = 0) {
  ctx.fillStyle = color;
  ctx.beginPath();
  ctx.roundRect(x, y, w, h, round);
  ctx.fill();
}

//# poly
function poly(points, fill, stroke, thick = 1) {
  ctx.beginPath();
  for (const p of points) {
    ctx.lineTo(p.x, p.y);
  }
  ctx.closePath();
  if (fill) {
    ctx.fillStyle = fill;
    ctx.fill();
  }
  if (stroke) {
    ctx.strokeStyle = stroke;
    ctx.lineWidth = thick;
    ctx.stroke();
  }
}

//# write
function write(text, x, y, color = '#26303d', size = 14, align = 'left') {
  ctx.fillStyle = color;
  ctx.font = size + 'px sans-serif';
  ctx.textAlign = align;
  ctx.textBaseline = 'middle';
  ctx.fillText(text, x, y);
}

//# arrow line
function arrow(x1, y1, x2, y2, color, thick = 2) {
  const angle = Math.atan2(y2 - y1, x2 - x1);
  const size = 5 + thick * 2;
  line(x1, y1, x2 - Math.cos(angle) * size * 0.7, y2 - Math.sin(angle) * size * 0.7, color, thick);
  ctx.fillStyle = color;
  ctx.beginPath();
  ctx.moveTo(x2, y2);
  ctx.lineTo(x2 - size * Math.cos(angle - 0.45), y2 - size * Math.sin(angle - 0.45));
  ctx.lineTo(x2 - size * Math.cos(angle + 0.45), y2 - size * Math.sin(angle + 0.45));
  ctx.fill();
}

//# panel
// 글 여러 줄을 흰 상자에 담아 보인다. 줄은 글 또는 [글, 색].
function panel(x, y, lines, size = 13) {
  const rows = lines.map((l) => (Array.isArray(l) ? l : [l, '#26303d']));
  const gap = size * 1.6;
  ctx.font = size + 'px sans-serif';
  const w = Math.max(...rows.map((r) => ctx.measureText(r[0]).width)) + 20;
  ctx.fillStyle = 'rgba(255,255,255,.93)';
  ctx.strokeStyle = '#d5dae1';
  ctx.lineWidth = 1;
  ctx.beginPath();
  ctx.roundRect(x, y, w, rows.length * gap + 12, 6);
  ctx.fill();
  ctx.stroke();
  ctx.textAlign = 'left';
  ctx.textBaseline = 'middle';
  rows.forEach(([text, color], i) => {
    ctx.fillStyle = color;
    ctx.fillText(text, x + 10, y + 6 + gap * (i + 0.5));
  });
}

//# graph
// 값 목록 여러 개를 선 그래프로 그린다. lines = [{ name, color, values }], 아래위 범위를 안 주면 값에 맞춘다.
function graph(x, y, w, h, title, lines, low, high) {
  const all = lines.flatMap((l) => l.values);
  const min = low ?? Math.min(...all, 0);
  const max = Math.max(high ?? Math.max(...all, 0), min + 1e-9);
  const top = y + 24;
  const tall = h - 30;
  const at = (v) => top + tall * (1 - (Math.min(max, Math.max(min, v)) - min) / (max - min));
  ctx.fillStyle = '#fff';
  ctx.strokeStyle = '#d5dae1';
  ctx.lineWidth = 1;
  ctx.fillRect(x, y, w, h);
  ctx.strokeRect(x, y, w, h);
  ctx.textBaseline = 'middle';
  ctx.font = '12px sans-serif';
  ctx.textAlign = 'left';
  ctx.fillStyle = '#26303d';
  ctx.fillText(title, x + 8, y + 12);
  ctx.textAlign = 'right';
  ctx.fillStyle = '#7b8794';
  const show = (v) => String(Number(v.toPrecision(3)));
  ctx.fillText(show(max), x + w - 6, top + 4);
  ctx.fillText(show(min), x + w - 6, y + h - 10);
  let nameX = x + 16 + ctx.measureText(title).width;
  ctx.textAlign = 'left';
  ctx.strokeStyle = '#e4e8ed';
  if (min < 0 && max > 0) {
    ctx.beginPath();
    ctx.moveTo(x, at(0));
    ctx.lineTo(x + w, at(0));
    ctx.stroke();
  }
  for (const l of lines) {
    ctx.strokeStyle = l.color;
    ctx.fillStyle = l.color;
    if (l.name) {
      ctx.fillText(l.name, nameX + 6, y + 12);
      nameX += ctx.measureText(l.name).width + 12;
    }
    ctx.lineWidth = 1.6;
    ctx.beginPath();
    const last = Math.max(1, (l.size ?? l.values.length) - 1);
    l.values.forEach((v, i) => ctx.lineTo(x + w * i / last, at(v)));
    ctx.stroke();
  }
}

//# addButton
// 캔버스 아래에 버튼을 넣는다
const bar = document.createElement('div');
bar.style.cssText = 'display:flex;flex-wrap:wrap;gap:6px;justify-content:center;padding:8px;background:#f3f5f8;border-top:1px solid #d5dae1';
canvas.after(bar);

function addButton(label, action) {
  const button = document.createElement('button');
  button.type = 'button';
  button.textContent = label;
  button.style.cssText = 'cursor:pointer;min-height:32px;padding:4px 12px;border:1px solid #c5ccd6;border-radius:6px;background:#fff;color:#1f2933;font:14px sans-serif';
  button.addEventListener('click', () => {
    action();
    canvas.focus();       // 바로 키보드를 쓸 수 있게 캔버스로 돌아간다
  });
  bar.append(button);
  return button;
}

//# modal
// 캔버스 안에 뜨는 상세 창. modal.open({ title, w, h, draw(x, y, w, h) }) 로 열고, draw() 의 맨 끝에서 modal.draw() 를 부른다.
// 제목 줄을 끌면 움직이고, 닫기 · Esc · 창 밖을 누르면 닫힌다. 열려 있는 동안 뒤의 그림은 눌리지 않는다.
const modal = {
  now: null,
  x: 0,
  y: 0,
  areas: [],
  at: { x: -1, y: -1 },
  drag: null,
  open(content) {
    if (!modal.now) {                                 // 이미 열려 있으면 그 자리에서 내용만 바꾼다
      modal.x = (width - Math.min(content.w, width - 16)) / 2;
      modal.y = (height - Math.min(content.h, height - 16)) / 2;
    }
    modal.now = content;
  },
  close() {
    modal.now = null;
    modal.areas = [];
  },
  // 창 안의 버튼. on 이면 눌린 모습
  button(label, x, y, w, action, on) {
    const over = modal.at.x >= x && modal.at.x <= x + w && modal.at.y >= y && modal.at.y <= y + 28;
    modal.areas.push({ x, y, w, h: 28, action });
    ctx.fillStyle = on ? '#1971c2' : over ? '#e7f0fa' : '#fff';
    ctx.strokeStyle = on ? '#1971c2' : '#c5ccd6';
    ctx.lineWidth = 1;
    ctx.beginPath();
    ctx.roundRect(x, y, w, 28, 5);
    ctx.fill();
    ctx.stroke();
    ctx.fillStyle = on ? '#fff' : '#26303d';
    ctx.font = '13px sans-serif';
    ctx.textAlign = 'center';
    ctx.textBaseline = 'middle';
    ctx.fillText(label, x + w / 2, y + 14);
  },
  // 이름과 값을 한 줄씩. list = [[이름, 값, 색(없어도 됨)], …]
  rows(x, y, w, list) {
    ctx.font = '13px sans-serif';
    ctx.textBaseline = 'middle';
    list.forEach(([name, value, color], i) => {
      ctx.textAlign = 'left';
      ctx.fillStyle = '#7b8794';
      ctx.fillText(name, x, y + 12 + i * 25);
      ctx.textAlign = 'right';
      ctx.fillStyle = color || '#26303d';
      ctx.fillText(value, x + w, y + 12 + i * 25);
      ctx.fillStyle = '#edf0f3';
      ctx.fillRect(x, y + 24 + i * 25, w, 1);
    });
  },
  // 상태를 색 있는 상자로
  badge(x, y, [name, color]) {
    ctx.font = '13px sans-serif';
    const w = Math.max(72, ctx.measureText(name).width + 20);
    ctx.fillStyle = color;
    ctx.beginPath();
    ctx.roundRect(x, y, w, 24, 5);
    ctx.fill();
    ctx.fillStyle = '#fff';
    ctx.textAlign = 'center';
    ctx.textBaseline = 'middle';
    ctx.fillText(name, x + w / 2, y + 12);
  },
  draw() {
    const m = modal.now;
    if (!m) {
      return;
    }
    const w = Math.min(m.w, width - 16);
    const h = Math.min(m.h, height - 16);
    modal.x = Math.max(0, Math.min(width - w, modal.x));
    modal.y = Math.max(0, Math.min(height - h, modal.y));
    const { x, y } = modal;
    modal.size = { w, h };
    modal.areas = [{ x: x + w - 38, y: y + 4, w: 32, h: 32, action: modal.close }];
    ctx.save();
    ctx.fillStyle = 'rgba(20,28,38,.28)';
    ctx.fillRect(0, 0, width, height);
    ctx.shadowColor = 'rgba(0,0,0,.28)';
    ctx.shadowBlur = 22;
    ctx.shadowOffsetY = 6;
    ctx.fillStyle = '#fff';
    ctx.beginPath();
    ctx.roundRect(x, y, w, h, 8);
    ctx.fill();
    ctx.shadowColor = 'transparent';
    ctx.clip();
    ctx.fillStyle = '#f1f4f8';
    ctx.fillRect(x, y, w, 40);
    ctx.fillStyle = '#26303d';
    ctx.font = 'bold 15px sans-serif';
    ctx.textAlign = 'left';
    ctx.textBaseline = 'middle';
    ctx.fillText(m.title, x + 16, y + 20, w - 64);
    ctx.strokeStyle = '#5c6773';
    ctx.lineWidth = 1.6;
    ctx.beginPath();
    ctx.moveTo(x + w - 27, y + 15);
    ctx.lineTo(x + w - 17, y + 25);
    ctx.moveTo(x + w - 17, y + 15);
    ctx.lineTo(x + w - 27, y + 25);
    ctx.stroke();
    m.draw(x + 16, y + 52, w - 32, h - 64);
    ctx.restore();
  }
};
for (const type of ['pointerdown', 'pointermove', 'pointerup', 'pointercancel', 'click', 'dblclick', 'wheel']) {
  canvas.addEventListener(type, (e) => {
    const [x, y] = [e.offsetX, e.offsetY];
    modal.at = { x, y };
    if (modal.skip && (type === 'click' || type === 'pointerup')) {      // 창을 닫은 그 누름이 뒤의 그림까지 가지 않게
      modal.skip = type !== 'click';
      modal.drag = null;
      e.stopImmediatePropagation();
      return;
    }
    if (!modal.now) {
      return;
    }
    e.stopImmediatePropagation();
    const { w = 0, h = 0 } = modal.size || {};
    const inside = (a) => x >= a.x && x <= a.x + a.w && y >= a.y && y <= a.y + a.h;
    const area = modal.areas.findLast(inside);
    if (type === 'pointerdown') {
      canvas.focus();
      modal.skip = true;
      if (area) {
        area.action();
      } else if (!inside({ x: modal.x, y: modal.y, w, h })) {
        modal.close();
      } else if (y < modal.y + 40) {
        canvas.setPointerCapture(e.pointerId);
        modal.drag = { dx: x - modal.x, dy: y - modal.y };
      }
    } else if (type === 'pointermove') {
      if (modal.drag) {
        modal.x = x - modal.drag.dx;
        modal.y = y - modal.drag.dy;
      }
      canvas.style.cursor = area ? 'pointer' : y < modal.y + 40 && inside({ x: modal.x, y: modal.y, w, h }) ? 'move' : 'default';
    } else if (type === 'pointercancel') {
      modal.drag = null;
    } else if (type === 'wheel') {
      e.preventDefault();
    }
  }, { passive: false });
}
canvas.tabIndex = 0;
canvas.style.outline = 'none';
canvas.addEventListener('mousedown', (e) => {
  if (modal.skip) {
    e.preventDefault();                               // 창에서 연 입력 칸이 바로 닫히지 않게
  }
});
canvas.addEventListener('keydown', (e) => {
  if (modal.now && e.key === 'Escape') {
    modal.close();
    e.stopImmediatePropagation();
  }
});

//# onKey
// 캔버스를 누르거나 버튼을 쓴 뒤 키보드를 받는다. action 이 true 를 돌려주면 브라우저의 기본 동작을 막는다.
canvas.tabIndex = 0;
canvas.style.outline = 'none';
canvas.addEventListener('pointerdown', () => canvas.focus());

function onKey(action) {
  canvas.addEventListener('keydown', (e) => {
    if (action(e.key, e)) {
      e.preventDefault();
    }
  });
}

//# mouse
const mouse = { x: 0, y: 0, down: false, over: false };
for (const type of ['pointerdown', 'pointermove', 'pointerup', 'pointercancel', 'pointerleave']) {
  canvas.addEventListener(type, (e) => {
    mouse.x = e.offsetX;
    mouse.y = e.offsetY;
    mouse.over = type !== 'pointerleave';
    if (type === 'pointerdown') {
      canvas.setPointerCapture(e.pointerId);
      mouse.down = true;
    } else if (type !== 'pointermove') {
      mouse.down = false;
    }
  });
}

//# pointed mouse modal
// 마우스를 올려 둔 것. 끌고 있거나 상세 창이 열려 있으면 null. pick(x, y) 는 그 자리의 물건을 돌려준다.
function pointed(pick) {
  return mouse.over && !mouse.down && !modal.now ? pick(mouse.x, mouse.y) || null : null;
}

//# onClick
// 물건을 눌렀다 떼면 action(물건, x, y) 을 부른다. 누른 채 움직였으면 끈 것으로 보고 부르지 않는다.
function onClick(pick, action) {
  let from = null;
  canvas.addEventListener('pointerdown', (e) => { from = e.button === 0 ? { x: e.offsetX, y: e.offsetY } : null; });
  canvas.addEventListener('pointermove', (e) => {
    if (e.buttons === 0) {
      canvas.style.cursor = pick(e.offsetX, e.offsetY) ? 'pointer' : 'default';
    }
  });
  canvas.addEventListener('pointerup', (e) => {
    const item = from && Math.hypot(e.offsetX - from.x, e.offsetY - from.y) < 4 ? pick(e.offsetX, e.offsetY) : null;
    from = null;
    if (item) {
      action(item, e.offsetX, e.offsetY);
    }
  });
}

//# field modal typeOver
// 상세 창 안의 입력 칸. 누르면 그 자리에서 고치고 save(값) 을 부른다. 지금 값이 숫자면 숫자만 받는다.
function field(label, x, y, w, value, save) {
  const left = 74;
  ctx.font = '13px sans-serif';
  ctx.textAlign = 'left';
  ctx.textBaseline = 'middle';
  ctx.fillStyle = '#7b8794';
  ctx.fillText(label, x, y + 14);
  ctx.fillStyle = '#fff';
  ctx.strokeStyle = '#c5ccd6';
  ctx.lineWidth = 1;
  ctx.beginPath();
  ctx.roundRect(x + left, y, w - left, 28, 5);
  ctx.fill();
  ctx.stroke();
  ctx.fillStyle = '#26303d';
  ctx.fillText(String(value), x + left + 8, y + 14, w - left - 16);
  modal.areas.push({ x: x + left, y, w: w - left, h: 28, action: () => typeOver(x + left, y - 3, w - left, 34, String(value), (text) => {
    const typed = text.trim();
    if (typeof value !== 'number') {
      save(typed);
    } else if (typed !== '' && Number.isFinite(+typed)) {
      save(+typed);
    }
  }) });
}

//# balloon mouse panel
// 마우스 옆에 뜨는 풍선. 화면 밖으로 나가지 않게 옮긴다. 줄은 글 또는 [글, 색].
function balloon(lines, size = 12) {
  ctx.font = size + 'px sans-serif';
  const w = Math.max(...lines.map((l) => ctx.measureText(Array.isArray(l) ? l[0] : l).width)) + 20;
  const h = lines.length * size * 1.6 + 12;
  panel(mouse.x + 14 + w > width ? Math.max(2, mouse.x - w - 10) : mouse.x + 14, Math.max(2, Math.min(mouse.y + 14, height - h - 2)), lines, size);
}

//# onDrag
// pick(x, y, hover) 가 돌려준 물건을 끌면 move(물건, x, y), 놓으면 drop(물건) 을 부른다. 잡은 자리의 차이는 여기서 뺀다.
// hover 가 true 면 마우스만 올린 것이라 고르지는 않는다.
function onDrag(pick, move, drop) {
  let held = null;
  canvas.addEventListener('pointerdown', (e) => {
    const item = e.button === 0 ? pick(e.offsetX, e.offsetY) : null;
    if (item) {
      canvas.setPointerCapture(e.pointerId);
      held = { item, dx: e.offsetX - (item.x ?? e.offsetX), dy: e.offsetY - (item.y ?? e.offsetY) };
    }
  });
  canvas.addEventListener('pointermove', (e) => {
    if (held) {
      move(held.item, e.offsetX - held.dx, e.offsetY - held.dy);
    } else {
      canvas.style.cursor = e.buttons === 0 && pick(e.offsetX, e.offsetY, true) ? 'grab' : 'default';
    }
  });
  for (const type of ['pointerup', 'pointercancel']) {
    canvas.addEventListener(type, () => {
      if (held && drop) {
        drop(held.item);
      }
      held = null;
    });
  }
}

//# dragPoints onDrag
// 점을 끌어 옮긴다. getPoints 는 { x, y } 배열을 돌려주는 함수, onMove 는 옮길 때마다 부를 함수(없어도 됨).
function dragPoints(getPoints, onMove) {
  const near = (x, y) => getPoints().find((p) => Math.hypot(p.x - x, p.y - y) < 16) || null;
  onDrag(near, (p, x, y) => {
    p.x = Math.min(width, Math.max(0, x));
    p.y = Math.min(height, Math.max(0, y));
    if (onMove) {
      onMove(p);
    }
  });
}

//# view
// 휠로 확대하고, 빈 곳을 끌면 화면이 움직인다. 그릴 때 view.start() 와 view.end() 사이에 그린다.
const view = {
  x: 0,
  y: 0,
  zoom: 1,
  at: (px, py) => ({ x: (px - view.x) / view.zoom, y: (py - view.y) / view.zoom }),
  start() {
    ctx.save();
    ctx.translate(view.x, view.y);
    ctx.scale(view.zoom, view.zoom);
  },
  end: () => ctx.restore(),
  // 가로 w, 세로 h 인 그림이 화면 가운데에 꽉 차게
  fit(w, h, gap = 30) {
    view.zoom = Math.max(0.01, Math.min((width - gap * 2) / w, (height - gap * 2) / h));
    view.x = (width - w * view.zoom) / 2;
    view.y = (height - h * view.zoom) / 2;
  }
};

// pick(x, y, hover) 가 물건을 돌려주면 그것을, 아니면 화면을 끈다. 좌표는 모두 그림 기준이다.
function dragView(pick, move, drop) {
  let held = null;
  canvas.addEventListener('pointerdown', (e) => {
    canvas.setPointerCapture(e.pointerId);
    const p = view.at(e.offsetX, e.offsetY);
    const item = e.button === 0 && pick ? pick(p.x, p.y) : null;
    held = item
      ? { item, dx: p.x - (item.x ?? p.x), dy: p.y - (item.y ?? p.y) }
      : { dx: e.offsetX - view.x, dy: e.offsetY - view.y };
  });
  canvas.addEventListener('pointermove', (e) => {
    const p = view.at(e.offsetX, e.offsetY);
    if (!held) {
      canvas.style.cursor = pick && e.buttons === 0 && pick(p.x, p.y, true) ? 'grab' : 'default';
    } else if (held.item) {
      move(held.item, p.x - held.dx, p.y - held.dy);
    } else {
      view.x = e.offsetX - held.dx;
      view.y = e.offsetY - held.dy;
    }
  });
  for (const type of ['pointerup', 'pointercancel']) {
    canvas.addEventListener(type, () => {
      if (held && held.item && drop) {
        drop(held.item);
      }
      held = null;
    });
  }
  canvas.addEventListener('wheel', (e) => {
    e.preventDefault();
    const zoom = Math.min(20, Math.max(0.05, view.zoom * Math.exp(-e.deltaY * 0.0012)));
    view.x = e.offsetX - (e.offsetX - view.x) * zoom / view.zoom;
    view.y = e.offsetY - (e.offsetY - view.y) * zoom / view.zoom;
    view.zoom = zoom;
  }, { passive: false });
}

//# typeOver
// 캔버스 위에 입력 칸을 잠깐 띄워 글을 받는다. 한글이 제대로 들어가려면 이 방법이 필요하다.
function typeOver(x, y, w, h, text, done) {
  const input = document.createElement('textarea');
  input.value = text;
  input.setAttribute('aria-label', '글');
  input.style.cssText = 'position:absolute;box-sizing:border-box;resize:none;border:2px solid #2f6fed;border-radius:6px;padding:6px;font:15px sans-serif;text-align:center;outline:none';
  input.style.left = canvas.offsetLeft + x + 'px';
  input.style.top = canvas.offsetTop + y + 'px';
  input.style.width = Math.max(80, w) + 'px';
  input.style.maxWidth = 'calc(100% - ' + input.style.left + ')';
  input.style.height = Math.max(34, h) + 'px';
  let open = true;
  const close = (keep) => {
    if (open) {
      open = false;
      if (keep && input.value !== text) {
        done(input.value);
      }
      input.remove();
      canvas.focus();
    }
  };
  input.addEventListener('blur', () => close(true));
  input.addEventListener('keydown', (e) => {
    if (e.key === 'Escape') {
      close(false);
    } else if (e.key === 'Enter' && !e.shiftKey && !e.isComposing) {
      e.preventDefault();
      close(true);
    }
  });
  canvas.parentElement.append(input);
  input.focus();
  input.select();
}

//# copyText
// 글을 클립보드에 넣는다. navigator.clipboard 는 https 가 아니면 쓸 수 없어 이 방법을 쓴다.
function copyText(text) {
  const area = document.createElement('textarea');
  area.value = text;
  area.style.cssText = 'position:absolute;top:0;opacity:0';
  canvas.parentElement.append(area);
  area.select();
  document.execCommand('copy');
  area.remove();
}

//# tableButtons addButton typeOver copyText
// 「표로 넣기」(엑셀에서 복사해 붙여 넣기) · 「표로 복사」 버튼. 첫 줄은 칸 이름이고, 칸 수와 숫자 칸이 보기와 다른 줄은 건너뛴다.
function tableButtons(names, getRows, setRows) {
  const text = () => [names, ...getRows()].map((r) => r.join('\t')).join('\n');
  addButton('표로 넣기', () => {
    const numeric = getRows()[0].map((v) => typeof v === 'number');
    typeOver(16, 16, Math.min(420, width - 32), height - 32, text(), (typed) => {
      const rows = typed.split('\n').map((l) => l.replace(/\r$/, '').split('\t').map((v) => v.trim()))
        .filter((r) => r.length === names.length && r.join() !== names.join() && r.every((v, i) => !numeric[i] || v !== '' && Number.isFinite(+v)))
        .map((r) => r.map((v, i) => (numeric[i] ? +v : v)));
      if (rows.length) {
        setRows(rows);
      }
    });
  });
  addButton('표로 복사', () => copyText(text()));
}

//# tail
/* ---------- 시작 ---------- */
function resize() {
  const ratio = window.devicePixelRatio || 1;
  width = canvas.clientWidth;
  height = canvas.clientHeight;
  canvas.width = Math.round(width * ratio);
  canvas.height = Math.round(height * ratio);
  ctx.setTransform(ratio, 0, 0, ratio, 0, 0);
  layout();
}
const watcher = new ResizeObserver(resize);
watcher.observe(canvas);
resize();

// draw(dt, time): 앞 그림에서 지난 초, 시작하고 지난 초
const began = performance.now();
let last = began;
let frame = requestAnimationFrame(loop);

function loop(now) {
  const dt = Math.min(0.05, Math.max(0, (now - last) / 1000));
  last = now;
  draw(dt, Math.max(0, now - began) / 1000);
  frame = requestAnimationFrame(loop);
}
