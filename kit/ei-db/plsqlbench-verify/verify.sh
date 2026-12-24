#!/bin/bash
# PL/SQL 작업대 예제 파일 하나를 실제 Oracle 에서 돌려 @out 을 써 넣는다. 쓰는 법은 README.md.
# ./verify.sh <예제 파일 이름> [제목에 들어간 글]
set -e
cd "$(dirname "$0")/.."
: "${PLSQL_JDBC:?ojdbc11 jar 경로}"
OUT=${PLSQL_CLASSES:-$(mktemp -d)}
JAVA_BIN=${JAVA_HOME:+$JAVA_HOME/bin/}
if [ ! -f "$OUT/ei/db/plsql/PlsqlBenchVerify.class" ]; then
  "${JAVA_BIN}javac" -encoding UTF-8 -proc:none -nowarn -d "$OUT" -sourcepath src -implicit:class \
    src/ei/db/plsql/PlsqlExamples.java src/ei/db/plsql/PlsqlRun.java test/ei/db/plsql/PlsqlBenchVerify.java
fi
"${JAVA_BIN}java" -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -cp "$OUT:resources:$PLSQL_JDBC" ei.db.plsql.PlsqlBenchVerify "resources/ei/db/plsql/$1" ${2:+"$2"}
