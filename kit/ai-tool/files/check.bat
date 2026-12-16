@echo off
rem 0단계 점검: 모델 없이 엔진(exe 방식 · DLL 방식)이 회사 PC 에서 막히는지 본다.
setlocal
set "HERE=%~dp0"
set "HERE=%HERE:~0,-1%"
set "MOA=%ProgramFiles%\JetBrains\Moa IDE"
if exist "%~dp0moa-path.txt" set /p MOA=<"%~dp0moa-path.txt"
if not exist "%MOA%\jbr\bin\java.exe" (
  echo Moa IDE 를 찾지 못했습니다: %MOA%
  echo 이 폴더의 moa-path.txt 에 Moa 설치 폴더를 한 줄로 적고 다시 실행하세요.
  pause
  exit /b 1
)
chcp 65001 > nul
"%MOA%\jbr\bin\java.exe" -Dstdout.encoding=UTF-8 --enable-native-access=ALL-UNNAMED -cp "%HERE%\check" EngineCheck "%HERE%"
pause
