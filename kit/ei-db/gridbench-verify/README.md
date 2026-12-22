# AG Grid 작업대 예제 점검

`resources/ei/db/grid/examples.txt` 의 예제와 DTO 로 만든 코드를 실제 AG Grid 에 붙여 「확인」을 돌리고, 결과 그림을 찍는다.
예제를 고치면 그림 이름이 바뀌므로 `--shot` 으로 다시 찍어야 `GridCheck` 가 통과한다. 안 쓰게 된 그림은 지운다(`GridCheck` 가 알려 준다).

필요한 것: JDK 21 이상, Node.js, Playwright 와 크로미움. 설치본에는 들어가지 않는다.

```
cd <빈 폴더>
npm init -y
npm i ag-grid-community@33.3.2 ag-grid-enterprise@33.3.2 ag-grid-react@33.3.2 ag-grid-vue3@33.3.2 react react-dom vue esbuild @vue/compiler-sfc pretendard

cd kit/ei-db
javac --release 21 -d <out> src/ei/db/grid/*.java src/ei/db/ts/TsModel.java src/ei/db/ts/TsGen.java src/ei/db/ts/JavaDtoParser.java test/ei/db/grid/GridCheck.java
java -cp <out>:resources ei.db.grid.GridCheck <dump 폴더>
node gridbench-verify/verify.js <dump 폴더> <npm 폴더>                         # JSP · React · Vue 모두
node gridbench-verify/verify.js <dump 폴더> <npm 폴더> --targets html --shot    # 그림 다시 찍기
node gridbench-verify/verify.js <dump 폴더> <npm 폴더> --only "합계"            # 제목에 이 글이 든 것만
```

33.3.2 와 37.0.0 에서 모두 통과해야 한다. `java -cp <out>:resources ei.db.grid.GridCheck` (폴더 없이)는 그리드 없이 도는 점검이다.
