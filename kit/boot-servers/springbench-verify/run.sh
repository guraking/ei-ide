#!/bin/bash
# Spring 어노테이션 작업대 예제를 실제 Spring Boot 3 로 컴파일 · 실행해 「동작」 줄을 확인한다.
# 쓰는 법: springbench-verify/run.sh [예제 파일...] [-- 제목에 들어간 글]
# 예제 파일을 안 주면 ../src/main/resources/springbench/examples.txt. JDK 21 · Maven · 인터넷(Maven Central) 필요.
set -euo pipefail
export LC_ALL=C.UTF-8
HERE=$(cd "$(dirname "$0")" && pwd)
WORK=${WORK:-/var/tmp/springbench-verify}
FILES=()
FILTER=()
while [ $# -gt 0 ]; do
  if [ "$1" = "--" ]; then shift; FILTER=("$@"); break; fi
  FILES+=("$(realpath "$1")"); shift
done
[ ${#FILES[@]} -eq 0 ] && FILES=("$HERE/../src/main/resources/springbench/examples.txt")
mkdir -p "$WORK"
[ -s "$WORK/cp.txt" ] || (cd "$HERE" && mvn -q dependency:build-classpath -Dmdep.outputFile="$WORK/cp.txt")
CP=$(cat "$WORK/cp.txt")
rm -rf "$WORK/tool" "$WORK/src" "$WORK/classes"
mkdir -p "$WORK/tool" "$WORK/classes"
javac -d "$WORK/tool" -cp "$CP" "$HERE/../src/main/java/local/bootservers/spring/SpringExamples.java" "$HERE"/src/bench/*.java 2>&1 | grep -v "^Picked up" || true
java -Dstdout.encoding=UTF-8 -cp "$WORK/tool:$CP" bench.SpringBenchVerify gen "${FILES[@]}" "$WORK/src" 2>&1 | grep -v "^Picked up"
find "$WORK/src" "$HERE/src/bench/support" -name '*.java' > "$WORK/sources.txt"
if ! javac -d "$WORK/classes" -cp "$WORK/tool:$CP" -parameters -proc:full -encoding UTF-8 -Xmaxerrs 500 @"$WORK/sources.txt" > "$WORK/javac.log" 2>&1; then
  grep -v "^Picked up" "$WORK/javac.log"; echo "컴파일 실패"; exit 1
fi
cp -r "$HERE/resources/." "$WORK/classes/"
java -Dstdout.encoding=UTF-8 -cp "$WORK/classes:$WORK/tool:$CP" bench.SpringBenchVerify run "${FILES[@]}" "${FILTER[@]}" 2>&1 | grep -v "^Picked up"
