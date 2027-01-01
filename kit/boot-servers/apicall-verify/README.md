# 「예제 찾기」 외부 API 호출 예제 확인 (설치본에 안 들어감)

`src/main/resources/apicall/*.txt` 의 예제를 실제 Spring Boot 로 컴파일하고, 가짜 상대 서버를 호출해 「--- 동작」 줄이 맞는지 본다.
예제를 고치거나 더하면 반드시 두 판 다 돌려서 「N개 중 0개 실패」 를 확인한다. JDK 21 · Maven · Maven Central 이 필요하다(회사 PC 에서는 안 돌린다).

```
kit/boot-servers/apicall-verify/run.sh                       # Spring Boot 3.5 · 세 클라이언트 전부
BOOT=2 kit/boot-servers/apicall-verify/run.sh                # Spring Boot 2.7 · Java 8 문법 · RestTemplate · WebClient
PORT=18900 kit/boot-servers/apicall-verify/run.sh 내파일.txt -- 제목일부   # 고른 파일만. 동시에 돌릴 때는 PORT 를 다르게
```

- 파일 모양은 `ApiCallExamples.java` 머리말에 있다. 파일 하나가 그룹 하나, 보이는 순서는 `ApiCallExamples.FILES`.
- 예제 · 클라이언트마다 `bench.exNNNN.클라이언트` 패키지로 코드 · `BenchApp` · `BenchVerify`(「--- 확인」 코드)를 만들어 한 번에 컴파일하고, 하나씩 Spring 을 띄운다.
- `https://*.example.com` 은 가짜 서버(`FakeServer`, PORT)로, `https://self-signed.example.com` 은 스스로 서명한 인증서의 https 서버(PORT + 1)로, `C:/certs/partner-trust.p12` 는 그 인증서를 넣은 신뢰 저장소로 바뀐다.
- 「--- 서버」 줄은 `메서드 주소 | 상태 | 바디 || 지연=밀리초; 헤더이름=값`. 같은 주소를 여러 줄 쓰면 차례로 쓰고 마지막은 계속 쓴다. 상태에 `끊김` 을 쓰면 응답 없이 끊는다.
- 「--- 확인」 은 `c.row(n, 실제값)` 으로 동작 n 번째 줄과 견준다. 확인하지 않은 줄, 가짜 서버에 없는 요청이 있으면 실패다.
- 제목 끝이 `(Boot 2)` · `(Boot 3)` 인 예제는 그 판에서만 돈다.
