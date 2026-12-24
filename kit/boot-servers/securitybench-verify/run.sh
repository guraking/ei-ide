#!/bin/bash
# 로그인 · 권한 작업대 예제를 실제 Spring Boot 3 · 2.7 로 컴파일하고 Tomcat 으로 띄워 「동작」 줄을 확인한다.
# 쓰는 법: securitybench-verify/run.sh 3|27 [예제 파일...] [-- 제목에 들어간 글]
# 예제 파일을 안 주면 ../src/main/resources/securitybench/examples.txt. JDK 21 · Maven · 인터넷(Maven Central) 필요.
set -euo pipefail
export LC_ALL=C.UTF-8
HERE=$(cd "$(dirname "$0")" && pwd)
BOOT=$1; shift
case $BOOT in 3) POM=pom.xml; RELEASE=17;; 27) POM=pom27.xml; RELEASE=8;; *) echo "3 또는 27 을 주세요"; exit 1;; esac
CACHE=${CACHE:-/var/tmp/securitybench-verify}
FILES=(); FILTER=""
while [ $# -gt 0 ]; do
  if [ "$1" = "--" ]; then FILTER=${2:-}; break; fi
  FILES+=("$(realpath "$1")"); shift
done
[ ${#FILES[@]} -eq 0 ] && FILES=("$HERE/../src/main/resources/securitybench/examples.txt")
mkdir -p "$CACHE"
WORK=$(mktemp -d "$CACHE/run$BOOT.XXXX"); trap 'rm -rf "$WORK"' EXIT
[ -s "$CACHE/cp$BOOT.txt" ] || (cd "$HERE" && mvn -q -f $POM dependency:build-classpath -Dmdep.outputFile="$CACHE/cp$BOOT.txt")
unset JAVA_TOOL_OPTIONS _JAVA_OPTIONS
CP=$(cat "$CACHE/cp$BOOT.txt")
mkdir -p "$WORK/tool-src" "$WORK/tool" "$WORK/src" "$WORK/verify" "$WORK/classes"
cp -r "$HERE/src/." "$WORK/tool-src/"
[ "$BOOT" = 27 ] && find "$WORK/tool-src" -name '*.java' -exec sed -i 's/import jakarta\./import javax./' {} +
quiet() { grep -vE "^(Picked up|WARNING: )" || true; }
javac --release 21 -d "$WORK/tool" -cp "$CP" -parameters -proc:full -nowarn "$HERE/../src/main/java/local/bootservers/spring/SpringExamples.java" $(find "$WORK/tool-src" -name '*.java') 2>&1 | quiet
java -Dstdout.encoding=UTF-8 -cp "$WORK/tool:$CP" bench.SecurityBenchVerify gen $BOOT "$WORK" "$FILTER" "${FILES[@]}" 2>&1 | quiet
compile() { # 릴리스 소스폴더
  find "$WORK/$2" -name '*.java' > "$WORK/$2.txt"
  if ! javac -d "$WORK/classes" -cp "$WORK/classes:$WORK/tool:$CP" --release $1 -parameters -proc:full -encoding UTF-8 -Xmaxerrs 300 @"$WORK/$2.txt" > "$WORK/$2.log" 2>&1; then
    grep -v "^Picked up" "$WORK/$2.log"; echo "컴파일 실패 (Boot $BOOT, $2)"; exit 1
  fi
}
compile $RELEASE src
compile 21 verify
cp -r "$HERE/resources/." "$WORK/classes/"
SHARDS=${SHARDS:-3}; PIDS=()
for ((s = 0; s < SHARDS; s++)); do
  java -Dstdout.encoding=UTF-8 -Dserver.port=0 -XX:TieredStopAtLevel=1 -cp "$WORK/classes:$WORK/tool:$CP" bench.SecurityBenchVerify run $BOOT $s/$SHARDS "$FILTER" "${FILES[@]}" > "$WORK/out$s" 2>&1 &
  PIDS+=($!)
done
RC=0
for p in "${PIDS[@]}"; do wait "$p" || RC=1; done
for ((s = 0; s < SHARDS; s++)); do quiet < "$WORK/out$s"; done
exit $RC
