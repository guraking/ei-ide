@echo off
rem Moa AI 쿼리 도우미 실행(예전 자바 창. 브라우저 화면이 안 열릴 때 씀). Moa 의 jbr(Java)로 돈다. moa-path.txt 에 jbr 이 든 다른 설치 폴더(IntelliJ 등)를 적어도 된다.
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
rem 프로그램 jar: 이 폴더의 lib(zip 에 든 것), 없으면 Moa 의 ei-db 플러그인
set "CP=%MOA%\plugins\ei-db\lib\*"
if exist "%HERE%\lib\ei-db.jar" set "CP=%HERE%\lib\*"
if not exist "%HERE%\lib\ei-db.jar" if not exist "%MOA%\plugins\ei-db\lib\ei-db.jar" (
  echo 프로그램 jar 가 없습니다. moa-ai-1-program.zip 을 다시 풀거나 1150 이후 판 Moa 를 설치하세요.
  pause
  exit /b 1
)
rem 나눠 받은 모델 · 그래픽 카드 엔진 조각(.001, .002 …)이 있으면 먼저 하나로 합친다(처음 한 번, 몇 분).
if exist "%HERE%\models\*.001" (
  "%MOA%\jbr\bin\java.exe" -cp "%CP%" ei.db.ai.app.Parts "%HERE%\models"
  if errorlevel 1 (
    pause
    exit /b 1
  )
)
if exist "%HERE%\engine\cuda\*.001" (
  "%MOA%\jbr\bin\java.exe" -cp "%CP%" ei.db.ai.app.Parts "%HERE%\engine\cuda"
  if errorlevel 1 (
    pause
    exit /b 1
  )
)
start "" "%MOA%\jbr\bin\javaw.exe" -Dmoa.ai.home="%HERE%" -Dfile.encoding=UTF-8 -cp "%CP%" ei.db.ai.app.AiApp
