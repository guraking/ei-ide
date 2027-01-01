# 「예제 찾기」 Vue · React 예제 점검 · 그림 · JavaScript 코드

`src/main/resources/vuereact/*.txt` 의 예제를 실제 Vue 3 · React 19 로 돌려 「확인」 영역을 통과하는지 보고, 결과 그림(`vuereact/img`)과 JavaScript 코드(`vuereact/js`)를 만든다.
예제는 TypeScript 로만 쓴다. 작업대는 브라우저를 띄우지 않고 이 그림만 보인다. 설치본에는 이 폴더가 들어가지 않는다.

```
cd <빈 폴더>
npm init -y
npm i vue@3 vue-router@4 pinia react@19 react-dom@19 react-router-dom@7 zustand axios esbuild @vue/compiler-sfc@3 typescript@5 vue-tsc @types/react@19 @types/react-dom@19 pretendard

cd <저장소>/kit/boot-servers/vuereact-verify
node verify.js <npm 폴더> --file 05 --only "페이징"    # 05 로 시작하는 파일에서 제목에 이 글이 든 예제만
node verify.js <npm 폴더> --file 05 --preview <폴더>   # Vue · React 그림을 따로 뽑아 견주기
node verify.js <npm 폴더> --file 05 --write           # 문제가 없으면 그 파일 예제의 그림 · JavaScript 를 쓴다(파일마다)
node verify.js <npm 폴더> --file 05 --strict          # React 를 StrictMode 로. 요청 · 실행 횟수를 세는 점검은 걸리는 것이 정상
```

- 예제마다 Vue · React × TypeScript · JavaScript 네 번 돌리고, 화면 글이 같은지 견준다. 타입은 vue-tsc · tsc strict 로 본다(`--no-types` 로 건너뜀).
- 예제를 고치면 이름(내용 해시)이 바뀌므로 `--write` 로 다시 써야 `VueReactBenchCheck` 가 통과한다. 안 쓰게 된 파일은 `--write` 때 지운다.
- `to-js.js` 가 타입을 지워 JavaScript 를 만든다. enum · 함수 오버로드 · 템플릿 안의 `as` 는 쓰지 않는다. defineProps 타입은 같은 파일에 둔다.
- 「서버」 영역은 가짜 서버(`$status` · `$delay` · `$fail` · `$file` 로 실패 · 지연 · 파일 응답), 「확인」 영역 함수는 `verify.js` 의 `helpers`.
- PC 가 바쁘면 시간에 기대는 점검이 흔들릴 수 있다. 다른 일이 없을 때 돌린다.
