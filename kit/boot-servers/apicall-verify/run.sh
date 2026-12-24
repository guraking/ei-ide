#!/bin/bash
# 외부 API 호출 작업대 예제를 실제 Spring Boot 로 컴파일하고, 가짜 상대 서버에 호출해 「동작」 줄을 확인한다.
# 쓰는 법: [BOOT=2] [PORT=18777] apicall-verify/run.sh [예제 파일...] [-- 제목 · 그룹에 들어간 글]
# BOOT=3(기본): Spring Boot 3.5, 세 클라이언트 모두. BOOT=2: Spring Boot 2.7 · Java 8 문법으로 RestTemplate · WebClient.
# 예제 파일을 안 주면 ../src/main/resources/apicall/*.txt. JDK 21 · Maven · 인터넷(Maven Central) 필요.
# 여러 개를 동시에 돌리려면 PORT(PORT+1 까지 씀)를 다르게 준다.
set -euo pipefail
export LC_ALL=C.UTF-8
HERE=$(cd "$(dirname "$0")" && pwd)
BOOT=${BOOT:-3}
PORT=${PORT:-18777}
BASE=${BASE:-/var/tmp/apicall-verify}
WORK=$BASE/$BOOT-$PORT
if [ "$BOOT" = 2 ]; then
  MARK=(2.7.18 org.apache.httpcomponents httpclient 2.3.2); RELEASE=8
else
  MARK=(3.5.16 org.apache.httpcomponents.client5 httpclient5 3.0.5); RELEASE=17
fi
FILES=()
FILTER=()
while [ $# -gt 0 ]; do
  if [ "$1" = "--" ]; then shift; FILTER=("$@"); break; fi
  FILES+=("$(realpath "$1")"); shift
done
[ ${#FILES[@]} -eq 0 ] && FILES=("$HERE"/../src/main/resources/apicall/*.txt)
mkdir -p "$WORK"
if [ ! -s "$BASE/cp$BOOT.txt" ]; then
  mkdir -p "$BASE/pom$BOOT"
  sed -e "s/@BOOT@/${MARK[0]}/" -e "s/@HTTPCLIENT_GROUP@/${MARK[1]}/" -e "s/@HTTPCLIENT@/${MARK[2]}/" -e "s/@MYBATIS@/${MARK[3]}/" "$HERE/pom.xml" > "$BASE/pom$BOOT/pom.xml"
  (cd "$BASE/pom$BOOT" && mvn -q dependency:build-classpath -Dmdep.outputFile="$BASE/cp$BOOT.txt")
fi
CP=$(cat "$BASE/cp$BOOT.txt")
unset JAVA_TOOL_OPTIONS
if [ ! -s "$BASE/server.p12" ]; then
  keytool -genkeypair -alias server -keyalg RSA -dname "CN=localhost" -ext "SAN=dns:localhost" -validity 3650 \
    -storetype PKCS12 -keystore "$BASE/server.p12" -storepass changeit 2>/dev/null
  keytool -exportcert -alias server -keystore "$BASE/server.p12" -storepass changeit -file "$BASE/server.cer" 2>/dev/null
  keytool -importcert -noprompt -alias server -file "$BASE/server.cer" -storetype PKCS12 -keystore "$BASE/trust.p12" -storepass changeit 2>/dev/null
fi
rm -rf "$WORK/tool" "$WORK/src" "$WORK/classes"
mkdir -p "$WORK/tool" "$WORK/classes" "$WORK/src"
quiet() { grep -v "^Picked up" || true; }
JAVA=(java -Dstdout.encoding=UTF-8 -Dapicall.boot="$BOOT" -Dapicall.port="$PORT" -Dapicall.base="$BASE")
javac -proc:none -encoding UTF-8 -d "$WORK/tool" -cp "$CP" "$HERE/../src/main/java/local/bootservers/apicall/ApiCallExamples.java" "$HERE"/src/bench/*.java 2>&1 | quiet
"${JAVA[@]}" -cp "$WORK/tool:$CP" bench.ApiCallVerify gen "${FILES[@]}" "$WORK/src" "${FILTER[@]}" 2>&1 | quiet
# 확인 코드(BenchVerify)는 하네스 쪽이라 Java 17 로, 예제 코드는 그 판의 Java 로 컴파일한다
find "$WORK/src" -name '*.java' ! -name 'BenchVerify.java' > "$WORK/sources.txt"
find "$WORK/src" -name 'BenchVerify.java' > "$WORK/verifies.txt"
if ! javac --release $RELEASE -d "$WORK/classes" -cp "$CP" -parameters -proc:full -encoding UTF-8 -Xlint:-options -Xmaxerrs 500 @"$WORK/sources.txt" > "$WORK/javac.log" 2>&1 \
  || ! javac -d "$WORK/classes" -cp "$WORK/classes:$WORK/tool:$CP" -proc:none -encoding UTF-8 -Xmaxerrs 500 @"$WORK/verifies.txt" >> "$WORK/javac.log" 2>&1; then
  quiet < "$WORK/javac.log"; echo "컴파일 실패"; exit 1
fi
"${JAVA[@]}" -cp "$WORK/classes:$WORK/tool:$CP" bench.ApiCallVerify run "${FILES[@]}" "${FILTER[@]}" 2>&1 | quiet
