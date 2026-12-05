@echo off
chcp 949 >nul
rem 위 줄: 이전 실행에서 바뀐 코드 페이지가 남아 있어도 아래 한글 줄을 바르게 읽도록, 한글이 나오기 전에 949 로 맞춘다.
rem KingGura IDE 윈도우 빌드. 이 파일과 같은 폴더에 intellij-community 소스가 받아져 있어야 한다.
rem 결과물: intellij-community\out\idea-ce\artifacts\moaide-*.exe. 기록: logs\build-windows.log
setlocal
cd /d "%~dp0"

if not exist "intellij-community\installers.cmd" (
    echo 소스가 없습니다: %CD%\intellij-community
    exit /b 1
)
if not exist "intellij-community\android\.git" (
    echo android 모듈이 없습니다: %CD%\intellij-community\android
    exit /b 1
)
if not exist "bundled-plugins\kinggura-sync\git\ucrt64\bin\git.exe" (
    echo MinGit 이 없습니다. 먼저 python kit\mingit\apply_mingit.py 를 실행하세요.
    exit /b 1
)
if not exist "bundled-plugins\boot-servers\web\servers\node_modules\typescript\lib\tsserver.js" (
    echo 웹 언어 서버가 없습니다. 먼저 python kit\web\apply_web.py 를 실행하세요.
    exit /b 1
)
if not exist "bundled-plugins\boot-servers\gradle\gradle-9.9.1\bin\gradle.bat" (
    echo 내장 Gradle 이 없습니다. 먼저 python kit\gradle\apply_gradle.py 를 실행하세요.
    exit /b 1
)
if not exist "bundled-plugins\boot-servers\gradle\gradle-8.14.7\bin\gradle.bat" (
    echo 내장 Gradle 이 없습니다. 먼저 python kit\gradle\apply_gradle.py 를 실행하세요.
    exit /b 1
)
if not exist "bundled-plugins\moa-complete\model\model.gguf" (
    echo 코드 완성 모델이 없습니다. 먼저 python kit\moa-complete\apply_model.py 를 실행하세요.
    exit /b 1
)
findstr /c:"Moa IDE" "intellij-community\community-resources\resources\idea\IdeaApplicationInfo.xml" >nul || (
    echo 이름 바꾸기가 적용되지 않은 소스입니다. 먼저 이름 바꾸기를 적용해야 합니다.
    exit /b 1
)
rem 손질 대본(이름 · 덜기 · 메뉴 · 기본값 · Git 인증 · Defender · 한국어 팩 · 그림 · 글꼴 파일)이 모두 들어갔는지 본다.
rem 하나라도 빠지면 빠진 단계와 돌릴 명령을 적고 멈춘다. 손질이 빠진 설치 파일이 릴리스로 올라가지 않게 한다.
rem 파이썬은 py 실행기(py -3)를 먼저, 없으면 python 을 쓴다.
set "KIT_PY="
where py >nul 2>nul && set "KIT_PY=py -3"
if not defined KIT_PY where python >nul 2>nul && set "KIT_PY=python"
if not defined KIT_PY (
    echo 파이썬이 없어 kit 손질을 확인하지 못했습니다. 파이썬을 설치한 뒤 다시 실행하세요.
    exit /b 1
)
%KIT_PY% "%~dp0kit\check_kit.py" || (
    pause
    exit /b 1
)

rem 개인용 설치 파일에 필요 없는 단계는 건너뛴다(메이븐 배포 묶음 · 소스 압축 · 검색 색인 · 다른 OS 용 묶음 등).
rem 메이븐 배포 묶음 단계는 이 PC에서 멈춘 적이 있다.
set "SKIP=maven_artifacts,sources_archive,search_index,cross_platform_dist,doc_authoring_assets,third_party_libraries,prebuild_shared_indexes,fus_metadata_bundle_step,repair_utility_bundle_step,lib_url_check,broken_plugins_list,windows_zip_archive,sbom"

if not exist logs mkdir logs
set "LOG=%CD%\logs\build-windows.log"

rem 판 번호 마지막 자리 N(263.8311.N)은 GitHub 마지막 릴리스 번호와 이 PC 의 build-number.txt 가운데 큰 쪽에 1 을 더한다.
rem 데스크탑 · 노트북 어느 쪽에서 빌드해도 다른 PC 가 올린 릴리스 다음 번호가 된다. build-number.txt 는 빌드가 성공했을 때만 올린다(멈추거나 실패한 빌드는 번호를 쓰지 않는다).
set "LAST=0"
if exist build-number.txt set /p LAST=<build-number.txt
set "REL=0"
for /f "tokens=3 delims=." %%a in ('gh release view --repo guraking/ei-ide --json tagName -q .tagName 2^>nul') do set "REL=%%a"
rem 숫자가 아닌 값은 set /a 에서 0 이 된다.
set /a LAST=LAST, REL=REL
if %REL%==0 echo GitHub 마지막 릴리스 번호를 읽지 못해 이 PC 의 build-number.txt(%LAST%) 다음 번호로 매깁니다. 다른 PC 와 번호가 겹칠 수 있습니다.
set /a N=LAST
if %REL% GTR %N% set /a N=REL
set /a N+=1
set "BUILD_NUMBER=263.8311.%N%"
echo 판 번호: %BUILD_NUMBER%
echo 빌드를 시작합니다. 기록: %LOG%

cd intellij-community
call installers.cmd -Dbuild.number=%BUILD_NUMBER% -Dintellij.build.target.os=current -Dintellij.build.target.arch=current -Dintellij.build.incremental.compilation=true -Dintellij.build.skip.build.steps=%SKIP% > "%LOG%" 2>&1
set "BUILD_RC=%ERRORLEVEL%"
rem 빌드가 끝나면(성공 · 실패 모두) 이 소스의 Bazel 서버(java.exe, 메모리 3GB 안팎)를 끈다. 다음 빌드는 서버를 새로 띄운다.
call bazel.cmd shutdown >nul 2>&1
chcp 949 >nul
rem 위 줄: 빌드 도구가 코드 페이지를 바꿔 두므로, 한글 줄을 읽기 전에 949 로 되돌린다. 빌드 결과는 chcp 가 errorlevel 을 덮기 전에 BUILD_RC 에 담는다.
if not "%BUILD_RC%"=="0" (
    echo 빌드 실패. 기록 마지막 부분:
    powershell -NoProfile -Command "Get-Content -Tail 40 '%LOG%'"
    pause
    exit /b 1
)
echo 완료. 결과물은 %CD%\out\idea-ce\artifacts 에 있습니다.
>"%~dp0build-number.txt" echo %N%
rem 노트북에 가져갈 수 있게 설치 파일을 release 폴더에도 둔다.
copy /Y "%~dp0intellij-community\out\idea-ce\artifacts\moaide-*.exe" "%~dp0release\" >nul && echo 설치 파일을 release 폴더에도 복사했습니다.
rem GitHub 릴리스는 파일 하나가 2 GiB 보다 작아야 한다(코드 완성 모델이 약 1 GB). 넘으면 올리지 않고 멈춘다.
%KIT_PY% "%~dp0kit\check_size.py" "%~dp0release\moaide-%BUILD_NUMBER%.exe" || (
    pause
    exit /b 1
)
rem IntelliJ IDEA 에 「디스크에서 설치」로 넣는 플러그인 zip 셋(kit\intellij\make_plugin_zips.py, 방금 빌드에 들어간 bundled-plugins jar 로 묶음).
rem 지난 빌드 zip 은 먼저 지운다. 만들지 못해도 설치 파일 빌드 · 릴리스는 그대로 간다.
set "PLUGIN_ZIPS=%~dp0release\intellij-plugins"
if exist "%PLUGIN_ZIPS%\*.zip" del /Q "%PLUGIN_ZIPS%\*.zip"
%KIT_PY% "%~dp0kit\intellij\make_plugin_zips.py" "%PLUGIN_ZIPS%" || echo IntelliJ 용 플러그인 zip 만들기 실패 - 릴리스에는 설치 파일만 올립니다.
set "ZIPS="
for %%z in ("%PLUGIN_ZIPS%\*.zip") do call set ZIPS=%%ZIPS%% "%%~fz"
rem 릴리스 설명은 수정내역.md 의 맨 위 절(「## 」 줄부터 다음 「## 」 줄 전까지)이다. 읽지 못하면 판 번호만 적는다.
rem 경로는 환경 변수로 넘겨 한글 경로를 PowerShell 따옴표 안에 쓰지 않는다.
set "CHANGELOG=%~dp0수정내역.md"
set "NOTES=%TEMP%\moaide-release-notes.md"
set "NOTESOPT=--notes-file"
set "NOTESVAL=%NOTES%"
powershell -NoProfile -Command "$t=[IO.File]::ReadAllText($env:CHANGELOG,[Text.Encoding]::UTF8); $m=[regex]::Match($t,'(?ms)^## .*?(?=^## |\z)'); if(-not $m.Success){exit 1}; [IO.File]::WriteAllText($env:NOTES,$m.Value.Trim(),(New-Object Text.UTF8Encoding $false))" || (set "NOTESOPT=--notes" & set "NOTESVAL=빌드 %BUILD_NUMBER%")
rem GitHub 릴리스로 올린다. gh 명령줄 도구가 있고 로그인돼 있어야 한다(winget install GitHub.cli → gh auth login). 없으면 건너뛴다.
where gh >nul 2>&1 || echo gh 명령줄 도구가 없어 GitHub 릴리스 업로드는 건너뜁니다.
where gh >nul 2>&1 && (
    gh release create "v%BUILD_NUMBER%" "%~dp0release\moaide-%BUILD_NUMBER%.exe" --repo guraking/ei-ide --title "Moa IDE %BUILD_NUMBER%" %NOTESOPT% "%NOTESVAL%" && echo GitHub 릴리스 v%BUILD_NUMBER% 로 올렸습니다. || echo GitHub 릴리스 올리기 실패 - gh 로그인과 같은 판 태그가 이미 있는지 확인하세요. 설치 파일은 release 폴더에 있습니다.
    rem 플러그인 zip 은 릴리스를 만든 뒤 따로 붙인다. 붙이기에 실패해도 설치 파일 릴리스는 남는다.
    if defined ZIPS gh release upload "v%BUILD_NUMBER%" %ZIPS% --repo guraking/ei-ide && echo IntelliJ 용 플러그인 zip 을 릴리스에 붙였습니다. || echo IntelliJ 용 플러그인 zip 붙이기 실패 - zip 은 %PLUGIN_ZIPS% 에 있습니다.
)
rem 더블클릭으로 돌렸을 때 결과를 읽을 수 있게 창을 닫지 않는다.
pause
exit /b 0
