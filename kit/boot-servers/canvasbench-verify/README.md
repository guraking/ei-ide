# 「캔버스 작업대」 예제 점검

`src/main/resources/canvasbench/*.txt` 의 예제를 실제 Chromium 으로 하나씩 띄워 에러 없이 그려지는지, 단추 · 끌기 · 슬라이더를 만져도 괜찮은지, 한 장 그리는 데 얼마나 걸리는지 본다.
설치본에는 이 폴더가 들어가지 않는다. 예제나 `helpers.js`, HTML · Vue · React 로 바꾸는 코드(`CanvasExamples`)를 고치면 다시 돌린다(안 하면 `CanvasBenchCheck` 실패).

```
cd <빈 폴더>
npm init -y && npm i vue@3 react@19 react-dom@19 esbuild @vue/compiler-sfc@3

cd <저장소>/kit/boot-servers
javac -encoding UTF-8 --release 21 -d <결과> src/main/java/local/bootservers/canvas/CanvasExamples.java src/test/java/local/bootservers/canvas/Canvas*.java
java -cp <결과>:src/main/resources local.bootservers.canvas.CanvasExport <내보낼 폴더>

cd canvasbench-verify
node verify.js <내보낸 폴더> --only 012,058 --shots <폴더>     # 몇 개만, 그림도 남기기
node verify.js <내보낸 폴더> --npm <npm 폴더> --write          # 모두. 문제가 없으면 checked.txt 에 지문을 쓴다
```

- `verify.js` 화면 점검. 번호는 내보낸 폴더의 `list.tsv` 에 있다.
- `logic.js` 답이 정해진 알고리즘(길 찾기 · 충돌 · 정렬 · 바코드 등)을 단순한 방법으로 구한 답과 견준다.
- `frameworks.js` 모든 예제를 실제 Vue 3 · React 19(StrictMode) 로 띄우고 없애, 없앤 뒤에도 그리기가 남는지 본다.
- PC 가 바쁘면 그리는 시간이 길게 나온다. 다른 일이 없을 때 돌린다.

## 예제 모양

- `## 묶음`, `### 제목`, 설명 줄, `@range 이름 최소 최대 간격 라벨`, `@text 이름 라벨`, `---`, 코드.
- 첫 줄에 `const option = { ... };`. `function draw(dt, time)` 은 꼭, `function layout()`(크기가 바뀔 때) · `function cleanup()`(없앨 때)은 있을 때만. 둘 다 함수 선언으로 쓴다.
- `helpers.js` 의 함수를 부르면 저절로 같이 붙는다. 예제에서 그 이름과 `bar` · `watcher` · `frame` · `last` · `began` 을 맨 바깥에 선언하지 않는다.
- `@raw` 는 공통 코드를 붙이지 않는다.
