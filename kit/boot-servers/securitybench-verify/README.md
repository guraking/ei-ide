# 「예제 찾기」 로그인 · 권한 예제 확인 (설치본에 안 들어감)

`src/main/resources/securitybench/examples.txt` 의 예제를 실제 Spring Boot 3.5 · 2.7 로 컴파일하고 Tomcat 으로 띄워, 「--- 동작」 줄이 맞는지 본다.
예제를 고치거나 더하면 두 버전 모두 돌려서 「N개 중 0개 실패」 를 확인한다. JDK 21 · Maven · Maven Central 이 필요하다(회사 PC 에서는 안 돌린다).

```
kit/boot-servers/securitybench-verify/run.sh 3                      # Spring Boot 3 으로 전부
kit/boot-servers/securitybench-verify/run.sh 27                     # Spring Boot 2.7 로 전부
kit/boot-servers/securitybench-verify/run.sh 3 내파일.txt -- 제목일부   # 고른 파일, 제목 · 그룹에 그 글이 든 것만
SHARDS=2 kit/boot-servers/securitybench-verify/run.sh 3             # 나눠 띄우는 수(기본 3)
```

- 2.7 은 작업대의 체크박스와 같은 변환(`SpringExamples.boot27`)을 거친 코드를 `--release 8` 로 컴파일한다. 변환으로 안 되는 예제는 「--- 코드 2.7」, 결과가 다른 예제는 「--- 동작 2.7」 을 따로 쓴다.
- `src/bench/support` 는 예제가 import 없이 쓰는 매퍼 · DTO · JwtProvider 등(같은 작업대의 다른 예제에 있는 것)이다. 사용자 · 역할 · 메뉴 데이터는 `resources/bench/data.sql`.
- H2 는 `(+)` 조인을 못 읽어 `OldJoin` 이 실행 직전에 바꾼다. 실제 Oracle 로 돌린 것은 아니다.

## 동작 줄

`요청 · 상황 | 결과 | 설명`

- 요청: `GET /api/parts`, `POST /api/parts {"partNo":"A-1"}`, `POST /login username=kim&password=1234`. 뒤에 두 칸 띄우고 괄호로 누가 · 무엇을 붙이는지 적는다. 여러 개는 `; ` 로 나눈다.
  - `(로그인 안 함)` · `(kim · USER)` · `(kim 토큰)` · `(kim / 1234)`(Basic) · `(CSRF 토큰)` · `(Origin: http://localhost:3000)`
- 결과: `200 OK` · `302 → /login` · `403 바디` · `200 OK · Set-Cookie: 없음`
- `고치기 전 · ` 으로 시작하면 「--- 고치기 전」 클래스로 띄운 서버에 보낸다.
- 여러 번 이어 부르거나 DB 를 보는 줄은 「--- 확인」 에 `c.http(줄 번호, 응답)` · `c.row(줄 번호, 실제값)` 로 쓴다. 확인하지 않은 줄이 있으면 실패다. 작업대에는 「--- 확인」 이 보이지 않는다.
- 「--- 확인」 의 첫 주석 `// DB 사용자` 는 로그인 사용자를 테이블에서 읽게 하고, `// 없는 주소는 404` 는 아무 주소에나 200 OK 로 답하는 확인용 컨트롤러를 끈다.
