// Copyright 2026 KingGura IDE. Use of this source code is governed by the Apache 2.0 license.
package com.intellij.ide.customization.java;

import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.AnActionWrapper;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.Constraints;
import com.intellij.openapi.actionSystem.CustomizedDataContext;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.actionSystem.Separator;
import com.intellij.openapi.actionSystem.impl.ActionConfigurationCustomizer;
import com.intellij.openapi.project.ProjectUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileManager;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 주 메뉴를 이클립스 순서로 다시 세운다.
 * File · Edit · Source · Refactor · Navigate · Search · Project · Run · (그 밖의 메뉴) · Moa · Window · Help
 *
 * View · Code · Build · Tools 메뉴는 주 메뉴에서만 빼고 동작 자체는 등록된 채로 둔다.
 * 그 안의 항목은 Source · Project · Window 메뉴에서 다시 참조하거나, Find Action 으로 계속 쓸 수 있다.
 * Git 처럼 여기 이름이 없는 메뉴는 지우지 않고 Run 과 Window 사이로 모은다.
 */
final class KingGuraMainMenuCustomizer implements ActionConfigurationCustomizer,
                                                  ActionConfigurationCustomizer.SyncHeavyCustomizeStrategy {
  private static final List<String> HEAD = List.of(
    "FileMenu", "EditMenu", "KG.SourceMenu", "RefactoringMenu", "GoToMenu", "KG.SearchMenu", "KG.ProjectMenu", "RunMenu");
  private static final Set<String> HIDDEN = Set.of("ViewMenu", "CodeMenu", "BuildMenu", "ToolsMenu");
  private static final List<String> TAIL = List.of("KG.MoaMenu", "WindowMenu", "HelpMenu");
  /** 우클릭 메뉴의 Moa ▸ 묶음(kit/menu/apply_menu.py). 그 자리에 보일 항목이 없으면 묶음째 숨긴다. */
  private static final List<String> MOA_POPUPS = List.of(
    "KG.MoaEditorPopup", "KG.MoaProjectPopup", "KG.MoaConsolePopup", "KG.MoaChangesPopup");
  /** 저장소 폴더를 알아보는 VCS 관리 폴더 이름(Git · SVN). */
  private static final List<String> REPO_DIRS = List.of(".git", ".svn");

  @Override
  public void customize(ActionManager actionManager) {
    if (!(actionManager.getAction("MainMenu") instanceof DefaultActionGroup mainMenu)) {
      return;
    }

    List<AnAction> others = new ArrayList<>();
    for (AnAction child : mainMenu.getChildActionsOrStubs()) {
      String id = actionManager.getId(child);
      if (id == null || (!HEAD.contains(id) && !HIDDEN.contains(id) && !TAIL.contains(id))) {
        others.add(child);
      }
    }

    mainMenu.removeAll();
    addById(mainMenu, HEAD, actionManager);
    for (AnAction other : others) {
      mainMenu.add(other, actionManager);
    }
    addById(mainMenu, TAIL, actionManager);

    // 인텔리제이의 Navigate 메뉴(GoToMenu)를 이클립스 이름으로 부른다.
    AnAction navigate = actionManager.getAction("GoToMenu");
    if (navigate != null) {
      navigate.getTemplatePresentation().setText("_Navigate");
    }

    for (String id : MOA_POPUPS) {
      AnAction popup = actionManager.getAction(id);
      if (popup != null) {
        popup.getTemplatePresentation().setHideGroupIfEmpty(true);
      }
    }

    addProjectRefreshToTreePopup(actionManager);
  }

  /**
   * 프로젝트 트리 우클릭 맨 위에 이클립스의 Maven › Update Project, Gradle › Refresh 에 해당하는 동작을 둔다.
   * 메이븐 · 그래들 플러그인은 이 플러그인보다 늦게 올라올 수 있어 XML 참조 대신 여기서 찾는다.
   * 동작이 없으면(플러그인을 끈 경우) 그 항목만 건너뛴다.
   */
  private static void addProjectRefreshToTreePopup(ActionManager actionManager) {
    if (!(actionManager.getAction("ProjectViewPopupMenu") instanceof DefaultActionGroup treePopup)) {
      return;
    }
    // Maven.ReimportProject: 고른 프로젝트만 다시 읽기(Maven 프로젝트가 아니면 스스로 숨는다. 저장소 폴더 줄은 MavenBelow 가 한 단계 아래 pom 을 넘긴다),
    // ExternalSystem.RefreshAllProjects: 그래들 프로젝트 전체 다시 읽기(연결된 프로젝트가 없어도 보이므로 GradleOnly 로 감싸 Gradle 프로젝트 줄에서만 보인다)
    List<AnAction> refresh = new ArrayList<>();
    AnAction maven = actionManager.getAction("Maven.ReimportProject");
    if (maven != null) {
      refresh.add(new MavenBelow(maven));
    }
    AnAction gradle = actionManager.getAction("ExternalSystem.RefreshAllProjects");
    if (gradle != null) {
      refresh.add(new GradleOnly(gradle));
    }
    if (refresh.isEmpty()) {
      return;
    }
    treePopup.add(Separator.getInstance(), Constraints.FIRST, actionManager);
    for (int i = refresh.size() - 1; i >= 0; i--) {
      treePopup.add(refresh.get(i), Constraints.FIRST, actionManager);
    }
  }

  /**
   * 고른 폴더 하나가 저장소 폴더(REPO_DIRS 가 바로 아래에 있음)이고 Maven 프로젝트 폴더가 아니며(pom.xml 없음) 바로 아래 폴더들에 pom.xml 이 있으면,
   * 그 pom 들을 고른 것으로 바꿔 넘긴다. 저장소 폴더만 보는 것은 메뉴를 열 때마다 큰 폴더(node_modules 등)의 아래를 훑지 않기 위해서다.
   * 빌드 파일이 한 단계 아래에 있는 저장소 폴더 줄(저장소\하위\pom.xml)에서도 Maven 다시 읽기가 보이고 그 안 프로젝트를 다시 읽는다.
   * 원래 동작은 넘긴 pom 중 하나라도 Maven 이 모르거나 무시한 것이면 통째로 숨으므로(MavenActionUtil.getMavenProjects),
   * pom 마다 원래 동작의 update 로 보이는지 먼저 보고 보이는 것만 넘긴다. 하나도 없으면 원래 선택 그대로 둔다. 그 밖의 선택은 그대로 넘긴다.
   */
  private static final class MavenBelow extends AnActionWrapper {
    private static final String POM = "pom.xml";

    MavenBelow(AnAction action) {
      super(action);
    }

    @Override
    public void update(AnActionEvent e) {
      super.update(below(e));
    }

    @Override
    public void actionPerformed(AnActionEvent e) {
      super.actionPerformed(below(e));
    }

    private AnActionEvent below(AnActionEvent e) {
      VirtualFile[] files = e.getData(CommonDataKeys.VIRTUAL_FILE_ARRAY);
      if (files == null || files.length != 1 || !files[0].isValid() || !files[0].isDirectory() || files[0].findChild(POM) != null
          || !isRepoDir(files[0])) {
        return e;
      }
      List<VirtualFile> poms = new ArrayList<>();
      for (VirtualFile child : files[0].getChildren()) {
        VirtualFile pom = child.isDirectory() ? child.findChild(POM) : null;
        if (pom != null && !pom.isDirectory()) {
          poms.add(pom);
        }
      }
      List<VirtualFile> known = new ArrayList<>();
      for (VirtualFile pom : poms) {
        // 고른 것이 하나면 원래 동작은 그 pom 하나로 판단한다. 같은 표시 객체를 쓰므로 아래 마지막 update 가 결과를 다시 쓴다.
        AnActionEvent one = withFiles(e, new VirtualFile[]{pom});
        getDelegate().update(one);
        if (one.getPresentation().isEnabledAndVisible()) {
          known.add(pom);
        }
      }
      return known.isEmpty() ? e : withFiles(e, known.toArray(VirtualFile.EMPTY_ARRAY));
    }

    private static AnActionEvent withFiles(AnActionEvent e, VirtualFile[] files) {
      return e.withDataContext(CustomizedDataContext.withSnapshot(e.getDataContext(), sink -> sink.set(CommonDataKeys.VIRTUAL_FILE_ARRAY, files)));
    }
  }

  /**
   * 고른 줄이 프로젝트 폴더가 아니면: 그 폴더나 그 위(프로젝트 폴더까지)에 Gradle 파일이 있거나 바로 아래 폴더에 있을 때만 보인다
   * (Gradle 프로젝트 안의 줄, 빌드 파일이 한 단계 아래인 저장소 폴더 줄). Maven 만 있는 저장소 줄에서는 숨는다.
   * 고른 줄이 없거나 프로젝트 폴더면 아래 규칙으로 본다.
   * 프로젝트 폴더와 그 아래 GRADLE_DEPTH 단계 어디에도 Gradle 파일이 없으면 숨긴다(Clone 이 자동 연결하는 깊이와 같다).
   * 숨김 폴더와 빌드 결과 · 내려받은 패키지 폴더(SKIP_DIRS, 자동 연결이 내려가지 않는 폴더와 같다)는 보지 않는다.
   * 찾은 결과는 프로젝트 폴더와 VFS 구조 변경 횟수(파일 만들기 · 지우기 · 이름 바꾸기)로 기억해, 그사이 바뀐 것이 없으면 다시 훑지 않는다.
   * shortcut: 연결 여부가 아니라 파일 유무로 본다. 이 모듈은 projectModel(ModuleManager)에 의존하지 않아 모듈 목록을 못 읽는다.
   */
  private static final class GradleOnly extends AnActionWrapper {
    private static final List<String> GRADLE_FILES = List.of("settings.gradle", "settings.gradle.kts", "build.gradle", "build.gradle.kts");
    private static final int GRADLE_DEPTH = 2;
    private static final Set<String> SKIP_DIRS = Set.of("target", "build", "out", "bin", "node_modules");

    /** 마지막으로 훑은 프로젝트 폴더 · 그때의 VFS 구조 변경 횟수 · 결과. 여러 스레드에서 update 가 불리므로 한 덩어리로 바꾼다. */
    private record Scan(VirtualFile dir, long stamp, boolean found) {
    }

    private volatile Scan lastScan;

    GradleOnly(AnAction action) {
      super(action);
    }

    @Override
    public void update(AnActionEvent e) {
      super.update(e);
      if (!e.getPresentation().isVisible()) {
        return;
      }
      VirtualFile projectDir = e.getProject() == null ? null : ProjectUtil.guessProjectDir(e.getProject());
      VirtualFile selected = e.getData(CommonDataKeys.VIRTUAL_FILE);
      boolean shown = selected == null || selected.equals(projectDir) ? hasGradleFileCached(projectDir) : nearGradleFile(selected, projectDir);
      if (!shown) {
        e.getPresentation().setEnabledAndVisible(false);
      }
    }

    /** 고른 파일의 폴더나 그 위 폴더(projectDir 까지, projectDir 밖이면 맨 위까지)에 Gradle 파일이 있거나, 그 폴더가 저장소 폴더이고 바로 아래 폴더에 있으면 true. */
    private static boolean nearGradleFile(VirtualFile selected, VirtualFile projectDir) {
      VirtualFile dir = selected.isDirectory() ? selected : selected.getParent();
      for (VirtualFile up = dir; up != null; up = up.getParent()) {
        if (hasGradleFile(up, GRADLE_DEPTH)) {
          return true;
        }
        if (up.equals(projectDir)) {
          break;
        }
      }
      // 아래쪽은 저장소 폴더일 때만 본다(메뉴를 열 때마다 큰 폴더의 아래를 훑지 않게).
      return isRepoDir(dir) && hasGradleFile(dir, GRADLE_DEPTH - 1);
    }

    private boolean hasGradleFileCached(VirtualFile dir) {
      if (dir == null) {
        return false;
      }
      long stamp = VirtualFileManager.getInstance().getStructureModificationCount();
      Scan scan = lastScan;
      if (scan != null && scan.stamp() == stamp && scan.dir().equals(dir)) {
        return scan.found();
      }
      boolean found = hasGradleFile(dir, 0);
      lastScan = new Scan(dir, stamp, found);
      return found;
    }

    private static boolean hasGradleFile(VirtualFile dir, int depth) {
      if (dir == null || !dir.isDirectory()) {
        return false;
      }
      for (String name : GRADLE_FILES) {
        if (dir.findChild(name) != null) {
          return true;
        }
      }
      if (depth == GRADLE_DEPTH) {
        return false;
      }
      for (VirtualFile child : dir.getChildren()) {
        if (!child.getName().startsWith(".") && !SKIP_DIRS.contains(child.getName()) && hasGradleFile(child, depth + 1)) {
          return true;
        }
      }
      return false;
    }
  }

  /** 폴더 바로 아래에 VCS 관리 폴더(.git · .svn)가 있으면 true. */
  private static boolean isRepoDir(VirtualFile dir) {
    for (String name : REPO_DIRS) {
      if (dir.findChild(name) != null) {
        return true;
      }
    }
    return false;
  }

  private static void addById(DefaultActionGroup group, List<String> ids, ActionManager actionManager) {
    for (String id : ids) {
      AnAction action = actionManager.getAction(id);
      if (action != null) {
        group.add(action, actionManager);
      }
    }
  }
}
