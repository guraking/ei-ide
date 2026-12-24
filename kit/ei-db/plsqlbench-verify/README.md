# PL/SQL 작업대 예제 점검

`resources/ei/db/plsql/*.txt` 의 예제를 실제 Oracle 에서 돌려 결과(`@out`)를 그 파일에 써 넣는다.
예제를 고치면 `@out` 옆의 해시가 맞지 않아 `PlsqlBenchCheck` 가 실패한다. 이 대본을 다시 돌리면 된다.

예제마다 스키마를 비우고 `setup.sql` 부터 다시 한 뒤, 이어서 한 번 더 돌려 두 번째에도 에러가 없는지 본다(창에서 「실행」 을 여러 번 누르는 것과 같음).
**스키마의 객체를 모두 지우므로 시험용 사용자로만 돌린다.** 이름이 `BENCH` 로 시작하지 않으면 멈춘다.

필요한 것: JDK 21 이상, Oracle 23ai(도커), ojdbc11. Java 예제에는 Spring(`spring-jdbc`) · MyBatis jar 도 필요하다. 설치본에는 들어가지 않는다.

```
docker run -d --name ora -p 1521:1521 -e ORACLE_PASSWORD=<비밀번호> gvenzl/oracle-free:23-slim

-- SYS 로 FREEPDB1 에 접속해서
CREATE USER BENCH1 IDENTIFIED BY bench QUOTA UNLIMITED ON USERS;
GRANT CONNECT, RESOURCE, CREATE VIEW, CREATE MATERIALIZED VIEW, CREATE SYNONYM, CREATE JOB TO BENCH1;
GRANT EXECUTE ON DBMS_LOCK TO BENCH1;
GRANT EXECUTE ON DBMS_CRYPTO TO BENCH1;

export PLSQL_URL=jdbc:oracle:thin:@localhost:1521/FREEPDB1 PLSQL_USER=BENCH1 PLSQL_PASSWORD=bench
export PLSQL_JDBC=<ojdbc11 jar> PLSQL_JAVA_CP=<Spring · MyBatis · ojdbc11 jar 를 : 로 이은 것>
./verify.sh cursor.txt                 # 고친 예제만
./verify.sh cursor.txt "FOR UPDATE"    # 제목에 이 글이 든 것만
PLSQL_ALL=1 ./verify.sh cursor.txt     # 모두 다시
```

`BENCH1` · `BENCH2` … 로 사용자를 나누면 파일 여럿을 동시에 돌릴 수 있다. 에러가 나면 안 되는 예제에서 에러가 나면 끝에 모아 알리고 실패로 끝난다.
