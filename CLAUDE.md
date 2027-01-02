# Moa IDE — 작업 안내 (Claude 용)

**목표: AI 를 못 쓰는 프로젝트에서 최대한 빠르게 작업하게 한다.** 모든 기능 · 작업대 · 예제는 이 목표로 만든다(아래 「지켜야 할 것」).

인텔리제이 커뮤니티 2026.3.2(태그 `idea/263.9005.84`)을 바탕으로 이클립스 흐름을 얹은 개인 IDE.
지금 상태 · 다음 할 일은 `진행상황.md`, 바뀐 내용은 `수정내역.md`, 사용법은 `README.md` · `docs/index.html`.

## 폴더
- 사용자 PC 원본: `D:\myide` (이 저장소 + 받은 소스 `intellij-community` + `backup` · `logs` · `tmpjars` · `release` 내용물)
- 사용자 설정 폴더: `%APPDATA%\JetBrains\MoaIDE2026.3` (시험용 플러그인은 `plugins\<이름>-N.jar`, 옛 판은 `..\_to_delete`)
- `kit/` 소스 손질 대본과 우리 플러그인 소스
  - `kit/ei-db` 데이터베이스(접속 · 콘솔 · 결과 · MyBatis · 생성 · ERD), 점검 `kit/ei-db/test/**/*Check.java`
  - `kit/ei-db/gridbench-verify` AG Grid 작업대 예제를 실제 AG Grid 로 확인하고 그림을 찍는 대본(`README.md`). 예제를 고치면 다시 돌린다(안 하면 `GridCheck` 실패)
  - `kit/ei-db/plsqlbench-verify` PL/SQL 작업대 예제를 실제 Oracle(도커)에서 돌려 결과를 예제 파일에 써 넣는 대본(`README.md`). 예제를 고치면 다시 돌린다(안 하면 `PlsqlBenchCheck` 실패)
  - `kit/boot-servers` 서버 창(스프링 부트 · WAS), 점검 `src/test/java`
  - `kit/boot-servers/vuereact-verify` 「예제 찾기」 Vue · React 예제를 실제 Vue · React 로 돌려 확인하고 그림 · JavaScript 코드를 만드는 대본(`README.md`). 예제를 고치면 다시 돌린다(안 하면 `VueReactBenchCheck` 실패)
  - `kit/boot-servers/securitybench-verify` 「예제 찾기」 로그인 · 권한 예제를 실제 Spring Boot 3 · 2.7 로 띄워 동작 줄을 확인하는 대본(`README.md`). 예제를 고치면 두 버전 모두 다시 돌린다
  - `kit/boot-servers/filebench-verify` 「예제 찾기」 파일 처리 예제를 실제로 돌려(SFTP · SSH · 텔넷은 테스트 서버에 붙여) 창에 보일 결과 `results.json` 을 만드는 대본(`README.md`). 예제를 고치면 `run.sh -w` 로 다시 돌린다(안 하면 `FileBenchCheck` 실패)
  - `kit/boot-servers/canvasbench-verify` 「캔버스 작업대」 예제를 실제 Chromium · Vue · React 로 돌려 확인하는 대본(`README.md`). 예제를 고치면 `--write` 로 다시 돌린다(안 하면 `CanvasBenchCheck` 실패)
  - `kit/boot-servers/apicall-verify` 「예제 찾기」 외부 API 호출 예제를 Spring Boot 3.5 · 2.7 로 컴파일하고 가짜 상대 서버를 호출해 「동작」 줄과 맞는지 보는 대본(`README.md`). 예제를 고치면 두 판 다 다시 돌린다
  - `kit/sync` 동기화 창(Git · SVN), 점검 `SyncCheck.java`
  - `kit/ko/apply_ko.py` 한국어 팩에 우리 번역 `kit/ko/override/<jar 안 경로>` 를 덮어 `bundled-plugins/localization-ko` 에 넣음(모양이 팩과 다르면 멈춤), 점검 `apply_ko_check.py`. 번역 기준은 `kit/ko/용어집.md`. 메뉴 · 단추도 한국어(2026-11-09부터, 우리 플러그인 `_ko` 도 같음)
  - `kit/mingit/apply_mingit.py` 설치본에 넣을 MinGit 을 받아 `bundled-plugins/kinggura-sync/git` 에 푼다(판 · SHA-256 고정, 저장소에는 안 올림). PC 에 Git 이 없을 때만 쓰인다
  - `kit/web/apply_web.py` 설치본에 넣을 Node.js 와 웹 언어 서버(vtsls · Vue · typescript 5)를 받아 `bundled-plugins/boot-servers/web` 에 넣는다(판 · SHA-256 고정, 저장소에는 안 올림). 인터넷이 막힌 PC 에서도 .js · .ts · .vue 언어 서버가 뜬다
  - `kit/gradle/apply_gradle.py` 설치본에 넣을 Gradle 배포본 둘(9 대 · 8 대, 판 · SHA-256 고정)을 받아 `bundled-plugins/boot-servers/gradle` 에 푼다(저장소에는 안 올림). IntelliJ 는 모든 Gradle 프로젝트를 이 Gradle 로 돌린다(wrapper 가 9 보다 낮은 판이면 8 대, apply_defaults 35)
  - `kit/git-auth` IntelliJ Git 이 https 원격에 인증을 환경값으로 넘기는 손질(`apply_git_auth.py`), 점검 `EiGitAuthCheck.java`
  - `kit/git-status` IntelliJ 가 Commit 창 변경 목록을 새로 읽을 때 저장소마다의 `git status` 와 켤 때 저장소 등록을 3개씩 동시에 돌리게 하는 손질(`apply_git_status.py`), 점검 `apply_git_status_check.py`
  - `kit/exit-fast` IDE 를 끄는 중이면 자동 빌드(Build project automatically)를 오래 기다리지 않게 하는 손질(`apply_exit_fast.py`, IntelliJ `BuildManager`), 점검 `apply_exit_fast_check.py`
  - `kit/git-widget` 상단 툴바 브랜치 단추가 IntelliJ 목록 대신 kinggura-sync 「브랜치 바꾸기」 창(`KingGura.SwitchBranch`)을 열게 하는 손질(`apply_git_widget.py`, IntelliJ `GitToolbarWidgetAction`), 점검 `apply_git_widget_check.py`
  - `kit/editor-tabs` 에디터 탭 끌기 손질(`apply_editor_tabs.py`, IntelliJ `DragHelper` · `JBTabsImpl` · 탭 배치): 탭 높이만큼 벗어나야 떼어 내기, 탭 줄 끝 빈 자리 · 단추에 놓으면 맨 뒤, 양 끝에서 저절로 넘기기, 휠 한 칸에 탭 하나. 점검 `apply_editor_tabs_check.py`
  - `kit/textmate-bundles` IntelliJ 에 없는 색칠 번들(Vue · Svelte · Astro · PostCSS · Sass · Stylus · GraphQL · TOML · PL/SQL · Kotlin 스크립트 · Protobuf · Prisma)을 소스의 내장 번들 폴더에 넣는다(`apply_textmate_bundles.py`). 소스를 새로 받으면 반드시 다시 돌린다(빠지면 `check_kit.py` 가 빌드를 멈춤)
  - `kit/defender` Microsoft Defender 알림의 「제외」 단추가 서명 없는 도우미 대본(`bin\defender-exclusions.ps1`)도 돌리게 하는 손질(`apply_defender.py`), 점검 `apply_defender_check.py`
  - `kit/git-retry` IntelliJ Git 의 서버 명령(Clone · Push · Fetch)이 보안 프로그램에 막혀 libcurl-4.dll 을 못 읽으면 1 · 2 · 3초 쉬고 세 번까지 다시 하는 손질(`apply_git_retry.py`), 점검 `apply_git_retry_check.py`
  - `kit/intellij/make_plugin_zips.py` 보안 프로그램이 Moa 를 막을 때 IntelliJ IDEA(2026.3 이상)에 「디스크에서 설치」로 넣을 플러그인 zip 셋을 묶는다(plugin.xml 판 표시 · Moa 전용 메뉴를 IntelliJ 메뉴로), 점검 `make_plugin_zips_check.py`. build-windows.bat 이 빌드 끝에 `release\intellij-plugins` 로 묶어 릴리스에 붙인다. 이 대본이 `make_tool_zips.py` 도 불러 Moa 에 든 Git · SVN · Gradle 과 Subversion 플러그인을 zip 으로 같이 만든다(점검 `make_tool_zips_check.py`, 경로를 설정에 넣는 코드는 kit/sync `ToolPlugins` · `GradleToolHome`). IntelliJ 에서만 도는 코드는 `MoaProduct.isMoa()` 로 가린다
  - `kit/ai-tool` 회사 PC 용 AI 쿼리 도우미 묶음(설치본에 안 넣음): 실행 대본 · 0단계 점검 · 사용법(`files/`), 엔진 만드는 법 · zip 모양(`README.md`). 코드는 ei-db `ei.db.ai`(엔진 · 대화 · 질문), `ei.db.ai.app`(따로 띄우는 프로그램), `ei.db.ai.ide`(Moa 「AI 대화」 창), 점검 `AiCheck.java`
  - `kit/patchlib.py` 손질 대본 공용(원문 정확히 한 번 찾기 · 전부 아니면 아무것도 안 씀 · 백업), `kit/check_kit.py` 빌드 전에 손질이 다 들어갔는지 확인(build-windows.bat 이 부름), 점검 `*_check.py`
  - `kit/customize.py`(brand · slim) · `kit/menu/apply_menu.py` · `kit/defaults/apply_defaults.py` · `kit/brand/apply_brand.bat` · `kit/check_update.py`(새 판 점검) · `kit/compile_plugins.py`(플러그인 3개 동시 컴파일 · 점검 → 본체 jar. `docs/index.html` 을 boot-servers jar 에, DB 드라이버(판 · SHA-256 고정, 저장소에는 안 올림)를 `bundled-plugins/ei-db/drivers` 에 넣는다)
- `bundled-plugins/<이름>/lib/*.jar` 는 빌드 때 본체에 들어간다. `release/플러그인설치.bat` 은 노트북 설치 대본.

## 바꿀 때마다 반영할 곳 (빠짐없이)
1. 본체 jar `D:\myide\bundled-plugins\<플러그인>\lib\*.jar`
2. 바로 시험할 사용자 플러그인 `%APPDATA%\JetBrains\MoaIDE2026.3\plugins\<이름>-N.jar` (N 하나 올림, 옛 것은 `_to_delete` 로 옮김)
3. kit 소스 (`D:\myide\kit\...`)
4. 이 저장소(깃허브 `guraking/ei-ide`) — 커밋 · 푸시
5. `README.md` · `docs/index.html` · `진행상황.md` · `수정내역.md`
6. 고치기 전 · 후 백업: `D:\myide\backup\ei-ide\<yyyyMMdd-HHmmss>-before-<이름>\`, `...-after-<이름>\`

## 지켜야 할 것
- **Moa 는 이클립스 방식으로 쓰는 인텔리제이다. 폴더를 열면 안의 저장소 · Maven · Gradle 프로젝트가 열 때마다 모두 저절로 붙어야 한다. 프로젝트 · Git 이 가장 먼저다.**
- **이 프로젝트의 목표는 AI 를 못 쓰는 프로젝트에서 최대한 빠르게 작업하게 하는 것이다.** 작업대 · 생성기 · 예제는 개발자 누구든 골라서 이름만 바꿔 바로 쓰는 모양으로 만든다. 「초급 · 특급」처럼 수준을 나누지 않는다. 예제는 한 가지씩 짧게, 실무 변수 케이스(값이 없을 때 · 여러 개일 때 · 조건이 바뀔 때)를 빠짐없이 많이 넣고, 창은 바로 쓸 수 있는 예제가 채워진 채로 연다.
  (2026-12-19 「ai를 못쓰는 프로젝트에서 최대한 빠르게 작업할수있게 우리 목표야」 · 「누가라도 개발자라면 바로 가져다가 쓸수있게」 · 「적게 주지마」)
- **점검은 실제 사용 흐름대로 한다:** 빈 설정으로 새로 설치 · 위에 덮어 설치 · 설정 가져오기 · Maven 을 한 번도 안 쓴 폴더를 처음 열 때와 두 번째 열 때 · 회사 Git/SVN 첫 연결 · 인터넷 없음.
- **찾은 것은 빌드 전에 모두 고친다. 「보고만」으로 남기지 않는다.** 우리 창은 모두 설정에서 고른 경로(Git · SVN · JDK 등)를 따른다.
  (2026-11-11 기본 점검 뒤 「보고만」 남긴 셋 때문에 빌드를 다시 해야 했다. 「빌드전에 고쳤어야지」 · 「지침서에 제대로좀 적어놔」)
- **PR 을 열기 전에 빡빡하게 코드 리뷰하고, 나온 것을 먼저 고친다.** 부르는 곳 · 같은 모양의 다른 곳 · 첫 실행과 두 번째 실행 · 빈 값 · 실패 경로 · IntelliJ 의 「처음 한 번만」 · 「새 프로젝트만」 조건을 본다. 컴파일 · 점검 통과만으로 「된다」고 하지 않는다. 여러 PR 을 합친 뒤에도 다시 본다.
  (2026-11-11 「제발 오류를 덜내게 빡빡하게 리뷰도 좀 했으면 좋겠어 지침서에 추가해줘」)
- **요청을 받으면 바로 개발하지 않는다. 먼저 「무엇을 어떻게 바꿀지」를 짧게 적고 「더 넣을 것 있으세요?」를 물어, 사용자가 덧붙일 내용을 다 말한 뒤(「진행」 · 「해줘」 · 「없어」) 한 번에 만든다.**
  (2026-10-24 이름 바꾸기 · 서버 표시 · 단추 위치가 몇 초 간격으로 이어 왔는데 하나씩 바로 만들고 시험판을 올려 「지침서에 바로 개발하지 말고 계속 내가 수용할 내용이 있는지 확인 후 개발하는 걸로」 지적을 받았다.)
- **「되돌려 · 롤백 · 예전껄로 · 다 빼줘」는 그 기능 전체를 처음 들어오기 전 모습으로 돌리라는 뜻이다. 최근 판에서 더한 것만 골라 빼지 말고, 그 기능에 붙은 단추 · 아이콘 · 메뉴 · 설정을 판을 거슬러 올라가 모두 찾아 뺀다.**
  (2026-10-24 「버튼들도 다 빼줘」를 1054 단추만으로 좁게 읽어 1053 의 Branches · Stash · Unstash 아이콘을 남겼고, 사용자가 세 번 다시 말해야 했다. 「분명 전부 이전껄로 해달라고 했어」)
  범위가 애매하면 넓은 쪽으로 하고, 무엇을 뺐는지 판별로 보고한다. 같은 요청을 다시 묻지 않는다.
- **AI 대화 창이 보여 주는 글은 Moa 코드가 모양을 잡는다. AI 에게 「이렇게 써라」고 부탁만 해 두지 않는다.** 답의 종류(정리 · 다시 묻기 · 설명 · 코드) 모두, 모델이 달라도 같은 모양이어야 한다.
  - 사용자가 답할 것 · 결론은 제목을 따로 두고, 질문은 답의 맨 끝에 번호마다 한 줄(추천은 그 아래 줄), 질문 사이는 빈 줄.
  - 한 줄에 여러 내용을 몰아 적지 않는다. md 제목과 `- ` 목록으로 나눈다. 같은 내용을 두 번 적지 않고, 요청 글을 통째로 다시 적지 않는다.
  - **줄바꿈:** 항목 하나에 한 줄, 문단 · 번호 사이는 빈 줄. 긴 문장은 두세 문장마다 줄을 바꾼다. 제목 아래 바로 글을 붙이지 않고 목록으로 나눈다. AI 가 줄을 안 바꿔 보내면 Moa 가 바꾼다.
  - AI 가 한 줄에 「1) … 2) …」로 몰아 써도 Moa 가 나눠 보인다. 실제로 받은 글 모양을 점검(`*Check.java`)의 입력으로 넣는다.
  (2026-12-30 묻는 답이 질문 셋 · 추천을 한 줄로 맨 위에 붙여 나와 「질문을 마지막에」 · 「어느게 질문인지도 모르겠어」 · 「보기가 힘들다고」 · 「계속 말을했는데」 · 「왜 계속 놓칠까?」. 12-29 에도 「너무 한줄로」 · 「md식으로 뿌려주면 안되나」 를 들었는데 그 답 하나만 고쳤다.)
- **AI 대화는 「메모리식 설계」 한 흐름이다: 소스를 읽고 → 정리(md) → 남은 질문을 좁혀 가며 답을 맞추고 → 「진행」 · 「착수」 뒤에만 코드.** 새로 만드는 일 · 작은 수정도 같다. Plan · Act 처럼 갈래를 다시 만들지 않는다. 진행하라는 말인지 애매하면 코드를 쓰지 않고 묻는다.
  - **하는 말의 뜻은 AI 가 말 전체를 읽고 정한다. Moa 가 말끝 · 물음표 · 낱말 하나로 「설명」 이나 「만들기」 를 정하지 않는다.** 어느 쪽인지 알 수 없으면 정리를 쓴다. 지적받은 말투 하나만 더하지 말고, 같은 뜻으로 할 수 있는 여러 말투를 점검 입력에 같이 넣는다.
    (2027-01-02 「만들수 있어?」 를 묻는 말로 읽어 설명만 했고, 물음표만 고치려 하자 「좀더 넓게 봐줘 질문의 형태와 내가 다양하게 말하거든」 · 「또 ? 이거 하나에만 반응하지 말고」)
  - 틀린 답을 하나씩 막는 규칙(특정 에러 · 특정 조건)을 Moa 에 더하지 않는다. AI 가 읽고 따져 보고, 모르면 묻게 한다.
  - 고친 뒤에는 `kit/ei-db/test/ei/db/ai/AiMemoRun.java` 로 실제 엔진에 여러 차례 물어 본다.
  (2026-12-31 「Plan, Act를 없애고 그냥 md 부터 만든후 하나씩 답을 맞춰가면서」 · 「결론을 낼때까지 질의」 · 「이렇게 하나만 잡을려고 안하고 추론을해서 잡는게 맞는거 같아」 · 「메모리식 설계라고하자」)
- **AI 대화에는 볼 필요 없는 글을 띄우지 않는다.** 초안 · 중간 알림 · 빈 제목(「AI 가 적지 않았습니다」)처럼 나왔다가 사라지거나 읽어도 할 일이 없는 글은 보이지 않고 `chat-trace.log` 에만 남긴다. 정리와 코드는 다 된 뒤 한 번만 보이고, 그동안에는 하는 일 한 줄만 둔다. 지나간 안내와 단추는 다음 말을 보내면 지운다.
  - 「진행」 뒤에는 파일을 하나씩 받아 바로 소스(메모리)에 넣어 보고 맞지 않는 곳을 그 자리에서 알린다(`AiMemo.Hands` · `AnswerSteps`). 끝나면 긴 코드 대신 파일 목록 · Diff · 「전부 적용」 · 「되돌리기」(`AnswerFiles` · `AiFilesPanel`). 소스는 사용자가 적용을 눌러야 바뀐다.
  (2026-12-31 「diff 나오면서 또 사라지고 후에 결과가 나오네」 · 「또 답변처럼 나오다가 검색 들어가네」, 2027-01-01 「클로드 너 vscode 플러그인처럼만 작동하면 좋겠는데」 · 「안봐도 되는 문구 튀어나오게 하지 말아져」)
- **한 군데를 지적받으면 같은 모양을 전부 찾아 한 번에 고친다(범용). 한 질문 · 한 모델 · 한 화면에 맞춰 고치지 않는다.** 같은 지적을 두 번 받지 않도록, 지적받은 그 자리에서 이 지침서에 적는다.
  (2026-12-30 「이봐 꼭 한가지만 말하면 그것만 할려고 하자나 범용으로 생각해」 · 「지금 너가 안지키는것들 지침서로 다 지정해줘」)
- **AI 대화를 고친 뒤에는 실제 화면(집 PC 의 Moa)을 직접 보고 말한다.** 점검 통과나 기록의 글자만으로 「읽기 좋아졌다」 · 「나아졌다」고 하지 않는다. 좋아졌는지는 사용자가 채점한 뒤에만 말한다. 보고는 「확인한 원인 / 고친 것 / 확인 못 한 것」 셋으로 적는다.
- **맹신하지 않는다.** 제목 · 기억 · 남의 요약으로 답하지 않고 소스 · 원문을 읽은 뒤 답한다. 이미 있는 기능인지 코드에서 확인하고 나서 「만들겠다」고 한다.
  (2026-12-30 「맹신하지말자 다시 찾아봐」)
- **AI 대화에서 Moa 가 정하는 것은 모두 기록(`chat-trace.log`)에 남긴다. 기록 없이 고르거나 · 자르거나 · 가리거나 · 건너뛰는 코드는 결함이다.** 기능을 만들 때 기록을 처음부터 같이 넣는다(`AiCuts.note(규칙, 무엇을 뺐나)`).
  - 한도로 자를 때는 AI 에게도 남은 것의 이름 · 줄 번호 · 개수를 알려 이어서 달라고 할 수 있게 한다. 「N곳 더」처럼 수만 적지 않는다.
  - 기록 머리에는 플러그인 판 · 모델 · 하는 일(정리 · 코드 · 설명) · 생각 단계를 적는다. 답이 틀리면 짐작하기 전에 기록부터 본다.
  (2026-12-30 검색 결과를 파일마다 6줄에서 말없이 가려 같은 쿼리를 두 번 놓쳤고, 무엇을 뺐는지 기록이 없어 짐작부터 했다. 「로그를 차라리 찍던지」 · 「왜 자꾸 로그를 안남길려고해..기초에 기초적인거자나」)
- **AI 대화 시험:** 사용자에게 넣어 달라는 질문은 전체 글을 복사 블록으로 준다. 채점 전에는 힌트(파일 · 원인 · 고칠 법)를 주지 않는다. 고칠 때 쓴 질문으로는 좋아졌다고 판단하지 않는다(처음 쓰는 질문으로만). 특정 프로젝트의 파일 · 테이블 이름을 Moa 규칙에 넣지 않는다. 생각 깊이를 낮추는 쪽으로 고치지 않는다.
  - **Claude 가 엔진으로 시험할 때 Moa 에 답을 주지 않는다.** 요청 글만 넣고, Moa 가 되물은 것에는 업무 결정만 짧게 답한다. 묻지 않은 것은 알려 주지 않고 「안 물음」으로 센다. 시험에서 놓친 경우를 Moa 의 지시문 · 규칙 · 예시에 넣지 않는다. 사용자에게 채점과 답을 말하는 것은 괜찮다.
  - 돌리기 전에 그 자료를 나중에 쓰는 배치 · 다른 화면까지 소스를 읽고 「잘못될 수 있는 경우」 목록을 만들어 둔다. 채점은 고칠 곳 · 컴파일만이 아니라 그 가운데 몇 개를 정리나 질문에 적었는지를 센다.
  (2027-01-01 카프카 컨슈머 시험에서 「답을 주면 안돼 테스트 할때」 · 「나한테 주는 답은 상관없어 너가 테스트할때」. 같은 시험에서 경우 일곱을 놓쳤는데 그동안 세지 않아 몰랐다: 「변수를 너무 많이 놓친거 같은데」 · 「왤케 놓치는게 많은거야」)
  (2026-12-28 「답을 주지말고 테스트 하자」 · 「똑같은걸로 걸러내면 안돼」, 12-30 「내용이 너무 적은데?」 · 「그렇지 이렇게 줘야지」)
- 사용자가 고치라고 한 것만 고친다. 원래 있던 코드를 바꾸거나 지울 때는 먼저 무엇을 어떻게 바꿀지 묻는다. 눈에 띈 다른 문제는 보고만.
- 할 수 있는 일은 사용자에게 단계를 시키지 말고 끝까지 직접 한다. 윈도우 명령은 cmd 기준(파워쉘 아님).
- 화면 글 · 알림 · 주석은 한국어. 회사 이름 대신 「당사」. 회사 소스는 클라우드로 옮기지 않는다.
- **화면 글의 개발 용어는 개발자가 부르는 말 그대로 쓴다(`kit/ko/용어집.md` 1번, 우리 창 글도 같음).** 테스트 · 밸리데이션 · 파라미터 · 필드 · 칼럼 · 펑션 · 에러 메시지 · 예상 결과 · Pass/Fail. 시험 · 인자 · 칸 · 유효성 검사 · 막힘처럼 번역한 말은 쓰지 않는다. 설명 문장만 쉬운 우리말로.
  (2026-12-19 입력 검증 작업대를 「시험 값 · 인자 · 막힘」으로 만들어 「전부 번역 용어가 이상한거 같아 항상 내가 개발용어로 해달라고 한거 같은데 지침서에 없었나?」.)
- 주석은 스펙만(작업 일지 · 감탄 금지). 향상된 for 문(stream.forEach 금지). 하드코딩 금지(이름 붙은 상수). 검증 · 에러 처리는 빼지 않는다.
- 만드는 SQL: Oracle 구식 조인(콤마 · WHERE AND · `(+)`), 쉼표는 줄 앞(`     , 칼럼`), SELECT 는 키워드만 한 줄, 표 · 칼럼 대문자 · 별칭 소문자, MyBatis 부등호는 CDATA.
- **칸 너비는 무조건 유동적으로.** 패널 · 목록 · 표 칸 · 분할선에 고정 픽셀 폭을 주지 않는다. 칸 사이는 끌 수 있는 스톡 Splitter 에 비율로(`setHonorComponentsMinimumSize(false)` 로 안쪽 글 최소 폭이 비율을 이기지 않게), 표 칸은 창 폭에 따라 늘고 사용자가 끌어 바꾼 값을 기억한다.
  (2026-11-02 Git Log 창이 2K 와이드 화면에서 커밋 표만 좁게 남아 「고정값으로 줘버리면 어떻게해」 · 「지침으로 넣어야겠다」.)
- **입력 칸은 짧게 만들지 않는다. 글 칸 · 목록 상자는 그 줄 폭을 다 채운다(FormBuilder 오른쪽 칸에 그대로 넣고 FlowLayout 줄에 넣지 않음, 열 수 지정 금지).** 짧게 둘 것은 숫자 칸(스피너)뿐이다.
  (2026-10-31 「확인할 글」, 2026-11-03 정규식 「그 밖의 글자」 칸이 몇 글자 폭이라 「왜 항상 짧게 만드는거야 길게좀 해줘 지침서에도 등록좀 해주라」 지적.)
- **선은 하나만. 도구 창 · 탭 안의 스크롤 칸 · 목록 · 나무에는 테두리를 주지 않는다(`ScrollPaneFactory.createScrollPane(c, true)`), 칸 사이는 `OnePixelSplitter`, 위 단추 줄은 아래 선 하나. 대화창에서 테두리 있는 칸끼리는 빈 틈 분할선(`JBSplitter`)으로 나눈다(테두리 + `OnePixelSplitter` 금지). 같은 줄을 두 번 보이지 않는다. 화면을 만들면 스톡 창(Find · Problems)과 나란히 놓고 선 · 여백 · 줄 높이가 같은지 본다.**
  (2026-11-14 코드 흐름 창이 테두리 두 줄 · 같은 줄 두 번으로 나와 「지침서에 ui좀 제대로 하라고 해놔줘 왜 매번 엉망이야 선이 두줄이고」.)
- **글꼴은 칸마다 정한다.** 코드 칸(`EditorTextField`)은 만들자마자 `setFontInheritedFromLAF(false)`(안 하면 화면 글꼴로 나옴). `JBTextArea` 는 문장이면 `JBFont.label()`, 코드 · 값이면 에디터 글꼴을 반드시 정한다(안 하면 윈도우의 옛 고정폭 한글). 에디터 글꼴 칸의 안내문은 글을 넣기 전에 `getEmptyText().setFont(JBFont.label())`(안 하면 끝이 잘림).
  (2026-12-23 TypeScript · JavaScript 작업대 「여기 폰트들 왜이래」 · 「여기는 왜 또 짤려」.)
- 화면 글이 칸을 넘치거나 겹치지 않게. 설명서는 1700 · 1100 · 390 폭에서 넘침 검사.
- `.bat` 은 CP949 · CRLF 로 저장한다. 실행 중인 `.bat` 은 고치지 않는다(cmd 가 위치로 다시 읽어 엉뚱한 줄을 실행할 수 있음).
- `수정내역.md` 의 맨 위 「## 」 절이 다음 빌드의 GitHub 릴리스 설명이 된다(`build-windows.bat`). 릴리스 뒤 바뀐 것은 새 절을 맨 위에 만든다.

## 빌드 (사용자 PC, cmd)
```
get-source.bat
python kit\customize.py intellij-community "Moa IDE" brand
python kit\customize.py intellij-community "Moa IDE" slim
python kit\menu\apply_menu.py intellij-community
python kit\defaults\apply_defaults.py intellij-community
python kit\git-auth\apply_git_auth.py intellij-community
python kit\defender\apply_defender.py intellij-community
python kit\git-retry\apply_git_retry.py intellij-community
python kit\git-status\apply_git_status.py intellij-community
python kit\exit-fast\apply_exit_fast.py intellij-community
python kit\git-widget\apply_git_widget.py intellij-community
python kit\editor-tabs\apply_editor_tabs.py intellij-community
python kit\textmate-bundles\apply_textmate_bundles.py intellij-community
python kit\ko\apply_ko.py
python kit\mingit\apply_mingit.py
python kit\web\apply_web.py
python kit\gradle\apply_gradle.py
kit\brand\apply_brand.bat
python kit\compile_plugins.py
build-windows.bat
```
- 판 번호 `263.9005.N`, N 은 GitHub 마지막 릴리스 번호와 이 PC 의 `build-number.txt` 중 큰 쪽 + 1(1000 이상, 성공한 빌드만 기록). 노트북에서 빌드하는 법은 `docs/노트북-빌드.md`. 결과 `release\moaide-263.9005.N.exe`, 끝나면 GitHub 릴리스로 올림.
- 커뮤니티 새 판: `python kit\check_update.py` (새 소스를 `intellij-community-new` 에 받아 kit 적용 · 플러그인 컴파일 · 판 번호 박힌 곳 보고).
  판을 올리면 `get-source.bat` 의 TAG · `build-windows.bat` 의 판 번호 앞자리를 바꾸고, 옛 `intellij-community` 폴더는 이름을 바꿔 둔 뒤 새로 받는다(`get-source.bat` 은 다른 판 폴더가 있으면 멈춘다).
  글이 맞아 손질이 들어가도 컴파일이 깨질 수 있다(옮겨진 클래스 · 빠진 import). 손질이 넣는 이름을 새 소스에서 하나씩 확인한다.

## 플러그인 컴파일 · 점검
- JDK 21 이상의 javac, `--release 21 -proc:none -XDaddTypeAnnotationsToSymbol=false`, classpath 는 같은 판 IDE 의 `lib/**/*.jar` 와 `plugins/**/lib/*.jar`
  (`kit/check_update.py` 의 `compile_plugins` 가 같은 일을 한다. 플랫폼 jar 는 `ideaIC-<판>.zip`, 없으면 `ideaIU-<판>.zip` 을 intellij-repository 에서 받는다).
- 결과 jar: 컴파일 결과 + 리소스(`resources/` 또는 `src/main/resources/`)를 묶는다.
- 빌드 전에는 `python kit\compile_plugins.py` 로 셋을 동시에 컴파일 · 점검해 본체 jar 를 바꾼다(지난 빌드 결과 `out\idea-ce\dist.all` 의 jar 를 classpath 로 씀. 지난 빌드가 없거나 다른 판이면 그 판의 플랫폼 jar 묶음을 `tmpjars` 에 받아 씀, 하나라도 실패하면 아무 jar 도 안 바꿈).
- 순수 논리(파서 · SQL 만들기 · 파일 형식)는 IntelliJ 클래스 없이 두고 `*Check.java`(main 자체 점검)로 확인. 모든 점검이 통과해야 반영한다.
