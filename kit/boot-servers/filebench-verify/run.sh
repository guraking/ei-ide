#!/bin/bash
# 파일 처리 작업대 예제를 실제로 컴파일 · 실행하고 결과(results.json)를 만든다.
# 쓰는 법: run.sh [-w] [-s] [-k 제목에 든 글] [예제 파일 이름...]   (예: run.sh -s fixed csv)
#   -w  results.json 에 쓴다. 없으면 저장된 결과와 견주기만 한다.   -s  출력과 만든 파일을 보인다.
# JDK 21 이상 · Maven · 인터넷(Maven Central) 필요. sftp · ssh 는 먼저 servers.sh 로 테스트 서버를 띄운다.
set -euo pipefail
export LC_ALL=C.UTF-8
HERE=$(cd "$(dirname "$0")" && pwd)
MAIN="$HERE/../src/main"
WORK=${WORK:-/var/tmp/filebench-verify}
GSON=${GSON:-$(find ~/.m2 -name 'gson-*.jar' 2>/dev/null | head -1)}
WRITE=false; SHOW=false; ONLY=
while getopts "wsk:" o; do
  case $o in w) WRITE=true;; s) SHOW=true;; k) ONLY=$OPTARG;; *) exit 2;; esac
done
shift $((OPTIND - 1))
if [ $# -eq 0 ]; then
  for f in "$MAIN"/resources/filebench/*.txt; do n=$(basename "$f" .txt); [ "$n" = helpers ] || set -- "$@" "$n"; done
fi
mkdir -p "$WORK"
for p in java8 java17; do
  [ -s "$WORK/$p.txt" ] || (cd "$HERE" && mvn -q -P$p dependency:build-classpath -Dmdep.outputFile="$WORK/$p.txt")
done
if [ -z "$GSON" ]; then
  mvn -q dependency:get -Dartifact=com.google.code.gson:gson:2.11.0
  GSON=$(find ~/.m2 -name 'gson-*.jar' | head -1)
fi
OUT=$(mktemp -d "$WORK/run.XXXXXX")
trap 'rm -rf "$OUT"' EXIT
unset JAVA_TOOL_OPTIONS _JAVA_OPTIONS
export SFTP_PASSWORD=${SERVER_PASSWORD:-batch1234!} SSH_PASSWORD=${SERVER_PASSWORD:-batch1234!} FTP_PASSWORD=${SERVER_PASSWORD:-batch1234!} TELNET_PASSWORD=${SERVER_PASSWORD:-batch1234!}
mkdir -p "$OUT/tool" "$OUT/8" "$OUT/17"
javac -d "$OUT/tool" -cp "$GSON" "$MAIN"/java/local/bootservers/lambda/LambdaBench.java "$MAIN"/java/local/bootservers/filebench/{FileExamples,FileBench,FileResults}.java \
  "$HERE"/../src/test/java/local/bootservers/filebench/FileCompile.java "$HERE"/src/local/bootservers/filebench/*.java
javac --release 8 -Xlint:-options -d "$OUT/8" -cp "$(cat "$WORK/java8.txt")" "$HERE"/src/moa/Support.java
javac --release 17 -d "$OUT/17" -cp "$(cat "$WORK/java17.txt")" "$HERE"/src/moa/*.java
STATUS=0
for v in 8 17; do
  CLASSPATH="$OUT/$v:$(cat "$WORK/java$v.txt")" java -Dstdout.encoding=UTF-8 -Dmoa.show=$SHOW -Dmoa.only="$ONLY" -Dmoa.servers="$HERE/servers.sh" -cp "$OUT/tool:$MAIN/resources:$GSON" \
    local.bootservers.filebench.FileBenchVerify $v "$MAIN/resources/filebench" $WRITE "$@" || STATUS=1
done
exit $STATUS
