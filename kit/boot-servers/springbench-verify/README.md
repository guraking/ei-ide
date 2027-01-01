# 「예제 찾기」 Spring 어노테이션 예제 확인 (설치본에 안 들어감)

`src/main/resources/springbench/examples.txt` 의 예제를 실제 Spring Boot 3.5 로 컴파일하고 띄워, 「--- 동작」 줄이 맞는지 본다.
예제를 고치거나 더하면 반드시 돌려서 「N개 중 0개 실패」 를 확인한다. JDK 21 · Maven · Maven Central 이 필요하다(회사 PC 에서는 안 돌린다).

```
kit/boot-servers/springbench-verify/run.sh                     # 예제 전부
kit/boot-servers/springbench-verify/run.sh 내파일.txt -- 제목일부  # 고른 파일, 제목 · 그룹에 그 글이 든 것만 실행
```

- 예제마다 `bench.exNNNN` 패키지로 코드 · `BenchApp` · `BenchVerify`(「--- 확인」 코드)를 만들어 한 번에 컴파일하고(`-parameters`, Lombok), 예제 하나씩 Spring 을 띄운다(포트 0, H2 메모리 DB, `resources/bench/schema.sql` · `data.sql`).
- HTTP 줄(`GET /api/parts?page=2`, `POST /api/parts {"partNo":"A"}`)은 MockMvc 로 보내 결과 칸(`200 {...}` · `400 예외이름 필드들` · `200 글`)과 견준다. 그 밖의 줄은 「--- 확인」 의 `c.row(n, 실제값)` · `c.http(n, 요청)` 로 맞춘다. 확인하지 않은 줄이 있으면 실패다.
- `src/bench/support` 는 예제가 import 없이 쓰는 매퍼 · DTO(사용자 프로젝트에 이미 있다고 보는 것)다.
