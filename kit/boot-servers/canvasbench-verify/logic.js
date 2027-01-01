// 답이 정해진 알고리즘 예제를 마구 만든 값으로 돌려, 느리지만 확실한 방법의 답과 견준다. verify.js 가 부른다.
const path = require('path');

/* global random, SORTS, moves, search, insert, remove, sorted, root, balanced, shortest, places, roads, tree, plan, jobs, pieces, pack, option,
   items, choose, compare, board, solve, can, SETS, hull, area, shops, triangulate, cross, inside, build, find, simplify, overlap, BARS, encode, width, height */
const TESTS = {
  '정렬 여섯 가지 비교': () => {
    for (let n = 0; n < 60; n++) {
      const list = Array.from({ length: n }, () => Math.floor(random(0, 20)));
      const want = [...list].sort((a, b) => a - b).join();
      for (const [name, sort] of Object.entries(SORTS)) {
        const a = [...list];
        moves.set(a, 0);
        for (const step of sort(a)) { void step; }
        same(a.join(), want, name + ' ' + list);
      }
    }
  },
  '이진 탐색으로 찾기': () => {
    const list = [1, 3, 5, 9, 12, 20];
    for (let v = 0; v < 22; v++) {
      const r = search(list, v);
      same(r.found, list.includes(v), 'found ' + v);
      same(r.index, list.filter((x) => x < v).length, 'index ' + v);
    }
  },
  '이진 탐색 트리': () => {
    const values = new Set();
    let tree = null;
    for (let i = 0; i < 2000; i++) {
      const v = Math.floor(random(0, 60));
      const put = Math.random() < 0.5;
      tree = put ? insert(tree, v) : remove(tree, v);
      values[put ? 'add' : 'delete'](v);
      same(sorted(tree).map((n) => n.value).join(), [...values].sort((a, b) => a - b).join(), 'tree');
    }
    same(sorted(balanced([1, 2, 3, 4, 5])).map((n) => n.value).join(), '1,2,3,4,5', 'balanced');
  },
  '가장 빠른 길 (다익스트라)': () => {
    for (let n = 0; n < 200; n++) {
      roads.forEach((r) => { r.closed = Math.random() < 0.3; });
      const far = places.map((_, i) => places.map((__, j) => (i === j ? 0 : Infinity)));
      roads.filter((r) => !r.closed).forEach((r) => { far[r.a][r.b] = far[r.b][r.a] = r.cost; });
      places.forEach((_, k) => places.forEach((__, i) => places.forEach((___, j) => { far[i][j] = Math.min(far[i][j], far[i][k] + far[k][j]); })));
      for (let i = 0; i < places.length; i++) {
        same(shortest(0, i).time, far[0][i], '0 → ' + i);
      }
    }
  },
  '모두 잇는 가장 짧은 선 (최소 신장 트리)': () => {
    for (let n = 0; n < 80; n++) {
      const list = Array.from({ length: 2 + n % 12 }, () => ({ x: random(0, 100), y: random(0, 100) }));
      const used = tree(list);
      let prim = 0;
      const done = [list[0]];
      while (done.length < list.length) {
        let best = null;
        for (const a of done) {
          for (const b of list.filter((p) => !done.includes(p))) {
            const d = Math.hypot(a.x - b.x, a.y - b.y);
            best = !best || d < best.d ? { b, d } : best;
          }
        }
        done.push(best.b);
        prim += best.d;
      }
      same(used.length, list.length - 1, '선 수');
      same(used.reduce((s, e) => s + e.length, 0).toFixed(6), prim.toFixed(6), '길이');
    }
  },
  '먼저 할 일부터 줄 세우기 (크리티컬 패스)': () => {
    const all = plan();
    jobs.forEach((j, i) => {
      const [days, slack] = [j.days, j.slack];
      j.days = days + slack;
      same(plan(), all, i + ' 여유만큼 늦어도 끝나는 날은 같음');
      j.days = days + slack + 1;
      same(plan(), all + 1, i + ' 하루 더 늦으면 밀림');
      j.days = days;
      plan();
    });
  },
  '상자에 빈틈없이 채우기': () => {
    for (let n = 0; n < 60; n++) {
      pieces.forEach((p) => { [p.w, p.h] = [Math.round(random(10, 200)), Math.round(random(10, 90))]; });
      const tall = pack();
      pieces.forEach((a, i) => {
        ok(a.ok && a.x >= 0 && a.x + a.w <= option.boxWidth && a.y >= 0 && a.y + a.h <= tall, '상자 밖');
        pieces.slice(i + 1).forEach((b) => ok(a.x + a.w <= b.x || b.x + b.w <= a.x || a.y + a.h <= b.y || b.y + b.h <= a.y, '겹침'));
      });
    }
  },
  '가방에 무엇을 담을까 (배낭 문제)': () => {
    for (let limit = 0; limit < 30; limit++) {
      let best = 0;
      for (let m = 0; m < 2 ** items.length; m++) {
        const chosen = items.filter((_, i) => m >> i & 1);
        if (chosen.reduce((s, i) => s + i[1], 0) <= limit) {
          best = Math.max(best, chosen.reduce((s, i) => s + i[2], 0));
        }
      }
      const r = choose(limit);
      same(r.worth, best, limit);
      same([...r.picked].reduce((s, i) => s + items[i][2], 0), best, limit + ' 담은 것');
    }
  },
  '두 글 차이 찾기 (편집 거리)': () => {
    const slow = (a, b) => (!a ? b.length : !b ? a.length : Math.min(slow(a.slice(1), b) + 1, slow(a, b.slice(1)) + 1, slow(a.slice(1), b.slice(1)) + (a[0] === b[0] ? 0 : 1)));
    for (let n = 0; n < 200; n++) {
      const [a, b] = [0, 1].map(() => Array.from({ length: Math.floor(Math.random() * 6) }, () => 'ab'[Math.floor(Math.random() * 2)]).join(''));
      const r = compare(a, b);
      same(r.cost[a.length][b.length], slow(a, b), a + ' ' + b);
      same(r.path.filter((p) => p.kind !== '그대로').length, slow(a, b), a + ' ' + b + ' 고친 수');
    }
  },
  '스도쿠 풀기': () => {
    for (const set of SETS) {
      [...set].forEach((v, i) => { board[i] = Number(v); });
      ok(solve(), '풀림');
      board.forEach((v, i) => ok(v && can(i, v) && (set[i] === '0' || Number(set[i]) === v), '규칙 ' + i));
    }
  },
  '점들을 감싸는 고무줄 (볼록 껍질)': () => {
    for (let n = 0; n < 200; n++) {
      const list = Array.from({ length: 3 + n % 30 }, () => ({ x: random(0, 500), y: random(0, 400) }));
      const h = hull(list);
      h.forEach((a, i) => {
        const b = h[(i + 1) % h.length];
        list.forEach((p) => ok((b.x - a.x) * (p.y - a.y) - (b.y - a.y) * (p.x - a.x) >= -1e-6, '밖에 있는 점'));
      });
    }
  },
  '가장 가까운 곳으로 나누기 (보로노이)': () => {
    const size = (s) => Math.abs(s.reduce((sum, p, i) => sum + p.x * s[(i + 1) % s.length].y - s[(i + 1) % s.length].x * p.y, 0)) / 2;
    const all = shops.map(area);
    near(all.reduce((s, a) => s + size(a), 0), width * height, 1, '넓이의 합');
    all.forEach((shape, i) => shape.forEach((p) => {
      const d = shops.map((s) => Math.hypot(s.x - p.x, s.y - p.y));
      near(d[i], Math.min(...d), 1e-6, '꼭짓점은 내 가게가 가장 가까움');
    }));
  },
  '점들을 삼각형으로 잇기 (들로네)': () => {
    for (let n = 0; n < 40; n++) {
      const list = Array.from({ length: 4 + n }, () => ({ x: random(0, 500), y: random(0, 400) }));
      triangulate(list).forEach((t) => list.forEach((p) => ok([t.a, t.b, t.c].includes(p) || (p.x - t.x) ** 2 + (p.y - t.y) ** 2 >= t.r - 1e-3, '원 안의 점')));
    }
  },
  '선끼리 만나는 점 찾기': () => {
    const p = (x, y) => ({ x, y });
    same(JSON.stringify(cross([p(0, 0), p(10, 10)], [p(0, 10), p(10, 0)])), '{"x":5,"y":5}', '가운데');
    same(cross([p(0, 0), p(4, 4)], [p(0, 10), p(10, 0)]), null, '못 미침');
    same(cross([p(0, 0), p(4, 0)], [p(0, 1), p(4, 1)]), null, '평행');
  },
  '점이 영역 안에 있는지': () => {
    const shape = [[0, 0], [10, 0], [10, 10], [5, 4], [0, 10]].map(([x, y]) => ({ x, y }));
    for (const [x, y, want] of [[5, 2, true], [5, 6, false], [1, 7, true], [9, 7, true], [11, 5, false], [-1, 0, false]]) {
      same(inside({ x, y }, shape), want, x + ',' + y);
    }
  },
  '가까운 것끼리만 견주기 (쿼드트리)': () => {
    for (let n = 0; n < 40; n++) {
      const list = Array.from({ length: n * 20 }, () => ({ x: random(0, 500), y: random(0, 400) }));
      const out = { looked: 0, hit: [] };
      find(build(list, 0, 0, 500, 400), 200, 150, 60, out);
      same(out.hit.length, list.filter((p) => Math.hypot(p.x - 200, p.y - 150) <= 60).length, '찾은 수');
    }
  },
  '꼬불꼬불한 선을 적은 점으로 줄이기': () => {
    const list = Array.from({ length: 200 }, (_, i) => ({ x: i, y: Math.sin(i / 9) * 40 + random(-2, 2) }));
    same(simplify(list, 0).length, 200, '0 이면 그대로');
    const few = simplify(list, 5);
    ok(few.length < 60 && few[0] === list[0] && few[few.length - 1] === list[199], '양 끝은 남음');
  },
  '겹친 자리만 빨갛게 (회전한 도형)': () => {
    const square = (x, y, s) => [[0, 0], [s, 0], [s, s], [0, s]].map(([a, b]) => ({ x: x + a, y: y + b }));
    const size = (s) => Math.abs(s.reduce((sum, p, i) => sum + p.x * s[(i + 1) % s.length].y - s[(i + 1) % s.length].x * p.y, 0)) / 2;
    near(size(overlap(square(0, 0, 10), square(6, 7, 10))), 12, 1e-9, '겹친 넓이');
    near(size(overlap(square(0, 0, 10), square(2, 2, 3))), 9, 1e-9, '안에 든 것');
    near(size(overlap(square(0, 0, 10), square(20, 0, 5))), 0, 1e-9, '떨어진 것');
  },
  '바코드 만들기 (CODE 128)': () => {
    ok(BARS.length === 106 && new Set(BARS).size === 106 && BARS.every((b) => [...b].reduce((s, v) => s + Number(v), 0) === 11), '무늬마다 11칸');
    const codes = encode('PJJ123C').slice(0, -7).match(/.{6}/g).map((b) => BARS.indexOf(b));
    same(codes.join(), '104,48,42,42,17,18,19,35,55', 'PJJ123C');
    same(encode('한글'), null, '쓸 수 없는 글자');
  }
};

// 페이지 안에서 쓰는 견주기. 첫 번째 틀린 것에서 멈춘다
const HELPERS = `
  const ok = (v, what) => { if (!v) throw new Error(what); };
  const same = (a, b, what) => ok(a === b, what + ': ' + a + ' ≠ ' + b);
  const near = (a, b, gap, what) => ok(Math.abs(a - b) <= gap, what + ': ' + a + ' ≠ ' + b);
`;

module.exports = async (browser, dir, rows) => {
  let bad = 0;
  const mine = rows.filter((r) => TESTS[r.title]);
  await Promise.all(mine.map(async (row) => {
    const page = await browser.newPage();
    await page.goto('file://' + path.resolve(dir, row.name + '.html'));
    const failed = await page.evaluate('(() => { cancelAnimationFrame(frame); try {' + HELPERS + '(' + TESTS[row.title] + ')(); return null; } catch (e) { return e.message; } })()');
    if (failed) {
      bad++;
      console.log('답이 틀림 ' + row.name + ' ' + row.title + ': ' + failed);
    }
    await page.close();
  }));
  console.log('답을 견준 알고리즘 ' + mine.length + '개');
  return bad;
};
module.exports.titles = Object.keys(TESTS);
