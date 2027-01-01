# 「예제 찾기」 파일 처리 예제 확인 (설치본에 안 들어감)

`src/main/resources/filebench/*.txt` 의 예제를 실제로 컴파일하고 돌려, 창이 보여 주는 실행 결과(`results.json`)를 만든다.
예제를 고치거나 더하면 반드시 `run.sh -w` 로 다시 돌린다. 안 하면 `FileBenchCheck` 가 「예제를 고친 뒤 결과를 다시 만들지 않음」 으로 실패한다.
JDK 21 이상 · Maven · Maven Central 이 필요하다(회사 PC 에서는 안 돌린다).

```
kit/boot-servers/filebench-verify/run.sh -w                  # 예제 전부 돌려 results.json 에 쓰기
kit/boot-servers/filebench-verify/run.sh                     # 저장된 결과와 견주기만
kit/boot-servers/filebench-verify/run.sh -s -k "고정 길이" fixed   # 고른 파일 · 제목만, 출력과 만든 파일 보기
```

## 확인하는 방법
- 예제마다 적힌 import 만으로 컴파일한다. Java 8 문법 · API(`--release 8`)가 기본이고 `@자바 17` 이 붙은 예제만 17 이다.
- 샘플 파일을 임시 폴더에 만들고 「사용」 코드를 돌린 뒤, 출력과 폴더에 남은 파일을 결과로 남긴다. 예외로 끝나면 실패다. `-w` 없이 돌리면 저장된 결과와 다른 예제도 실패다(시각 · 임시 이름이 결과에 섞이면 여기서 걸린다).
- `pom.xml` 의 두 프로필이 라이브러리 판을 정한다. `java8` 은 Spring 5.3 · JSch · Commons Net · Commons CSV · Commons Compress · zip4j · MyBatis, `java17` 은 Spring Batch 5 다. DB 는 H2 메모리 DB 를 쓴다.
- `src/moa/Support.java` · `BatchRun.java` 는 예제가 import 없이 쓰는 것(사용자 프로젝트에 이미 있다고 보는 DataSource · JobRepository 등)이다.

## SFTP · FTP · SSH · 텔넷
`servers.sh start` 로 OpenSSH(22 · 2222) · vsftpd(21, FTPS 포함) · telnetd(23)를 이 리눅스에 띄운 뒤 돌린다. 예제마다 계정 폴더를 처음 모양으로 돌린다.
계정 · `/etc/hosts` · sudo 설정을 바꾸므로 **버려도 되는 컨테이너에서만** root 로 쓴다. 테스트 계정 비밀번호는 `SERVER_PASSWORD` 로 바꾼다.

```
apt-get install -y openssh-server vsftpd inetutils-telnetd xinetd sudo openssl
kit/boot-servers/filebench-verify/servers.sh start
kit/boot-servers/filebench-verify/run.sh sftp ssh
kit/boot-servers/filebench-verify/servers.sh stop
```
