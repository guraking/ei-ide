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
