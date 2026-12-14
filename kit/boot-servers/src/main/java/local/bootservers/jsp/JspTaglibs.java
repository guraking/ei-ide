package local.bootservers.jsp;

import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ProjectRootManager;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileManager;
import com.intellij.psi.PsiDirectory;
import com.intellij.psi.PsiFile;
import com.intellij.psi.search.FilenameIndex;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.util.CachedValueProvider;
import com.intellij.psi.util.CachedValuesManager;
import com.intellij.psi.util.PsiModificationTracker;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * JSP 파일에서 쓸 수 있는 태그 라이브러리.
 * 접두어는 그 파일과 그 파일이 끼워 넣는(include) 파일의 taglib 지시문에서 읽고,
 * 라이브러리는 프로젝트와 라이브러리 jar 의 *.tld · 태그 폴더(tagdir)의 태그 파일 · 곁들인 JSTL 설명에서 찾는다.
 */
final class JspTaglibs {

    /** @param file TLD 파일. 곁들인 설명과 태그 폴더는 null. */
    record Lib(@NotNull Tld tld, @Nullable VirtualFile file) {

        /** 태그 이름으로 찾는다. 글자 그대로 없으면 대소문자를 가리지 않고 한 번 더 찾는다. */
        @Nullable Tld.Tag tag(@NotNull String name) {
            Tld.Tag tag = tld.tags().get(name);
            if (tag != null) return tag;
            for (Tld.Tag each : tld.tags().values()) {
                if (each.name().equalsIgnoreCase(name)) return each;
            }
            return null;
        }
    }

    private record Index(Map<String, Lib> byUri, Map<String, Lib> byShortName, Map<VirtualFile, Lib> byFile) {
    }

    private static final Logger LOG = Logger.getInstance(JspTaglibs.class);
    private static final String TLD_EXTENSION = "tld";
    private static final List<String> TAG_FILE_EXTENSIONS = List.of("tag", "tagx");
    /** 곁들인 설명(JSTL core · fmt · sql · xml, JSP 표준 액션). 프로젝트에 같은 uri 의 TLD 가 있으면 그쪽을 쓴다. */
    private static final List<String> BUNDLED = List.of("c", "fmt", "sql", "x", "jsp");
    private static final String BUNDLED_PATH = "/jsp/tld/";
    /** 접두어가 uri 가 아니라 태그 폴더를 가리킨다는 표시. */
    private static final String TAGDIR_MARK = "tagdir:";
    /** 끼워 넣기를 따라가는 깊이. 서로 끼워 넣는 파일에서 멈추게 한다. */
    private static final int MAX_INCLUDE_DEPTH = 8;

    private JspTaglibs() {
    }

    /**
     * 이 파일에서 접두어가 가리키는 라이브러리. 모르면 null
     * (선언이 없고 줄임 이름이 같은 라이브러리도 없거나, 선언은 있는데 그 TLD 를 못 찾았을 때).
     */
    static @Nullable Lib lib(@NotNull PsiFile file, @NotNull String prefix) {
        MoaJspFile jsp = JspWeb.jspFile(file.getOriginalFile());
        String declared = jsp == null ? null : prefixes(jsp).get(prefix);
        if (declared == null) return index(file.getProject()).byShortName().get(prefix);
        if (declared.startsWith(TAGDIR_MARK)) return tagdir(file, declared.substring(TAGDIR_MARK.length()));
        return byUri(file, declared);
    }

    /** 이 파일에서 쓸 수 있는 접두어 → 라이브러리(찾은 것만). 선언하지 않은 JSP 표준 액션(jsp)도 든다. */
    static @NotNull Map<String, Lib> libs(@NotNull PsiFile file) {
        Map<String, Lib> result = new LinkedHashMap<>();
        MoaJspFile jsp = JspWeb.jspFile(file.getOriginalFile());
        Set<String> prefixes = new TreeSet<>();
        if (jsp != null) prefixes.addAll(prefixes(jsp).keySet());
        prefixes.add(JspDirectiveNames.JSP_PREFIX);
        for (String prefix : prefixes) {
            Lib lib = lib(file, prefix);
            if (lib != null) result.put(prefix, lib);
        }
        return result;
    }

    /** uri 가 가리키는 라이브러리. 「/」로 시작하면 웹 뿌리 아래의 TLD 파일이다. */
    static @Nullable Lib byUri(@NotNull PsiFile file, @NotNull String uri) {
        Index index = index(file.getProject());
        Lib lib = index.byUri().get(uri);
        if (lib != null) return lib;
        VirtualFile tld = JspWeb.find(JspWeb.virtualFile(file), uri);
        return tld == null ? null : index.byFile().get(tld);
    }

    /** 알고 있는 uri 모두(완성용), 글자 순. */
    static @NotNull Set<String> uris(@NotNull Project project) {
        return new TreeSet<>(index(project).byUri().keySet());
    }

    /** uri 로 찾은 라이브러리의 줄임 이름(접두어 추천용). 모르면 null. */
    static @Nullable String shortName(@NotNull Project project, @NotNull String uri) {
        Lib lib = index(project).byUri().get(uri);
        return lib == null || lib.tld().shortName().isEmpty() ? null : lib.tld().shortName();
    }

    private static @NotNull Map<String, String> prefixes(@NotNull MoaJspFile jsp) {
        return CachedValuesManager.getCachedValue(jsp, () -> {
            Map<String, String> result = new HashMap<>();
            collect(jsp, result, new HashSet<>(), 0);
            return CachedValueProvider.Result.create(result, PsiModificationTracker.MODIFICATION_COUNT);
        });
    }

    private static void collect(MoaJspFile jsp, Map<String, String> result, Set<VirtualFile> visited, int depth) {
        VirtualFile file = JspWeb.virtualFile(jsp);
        if (file == null || !visited.add(file) || depth > MAX_INCLUDE_DEPTH) return;
        for (JspDirective directive : jsp.directives()) {
            String name = directive.getName();
            if (JspDirectiveNames.TAGLIB.equals(name)) {
                String prefix = directive.value(JspDirectiveNames.PREFIX);
                String uri = directive.value(JspDirectiveNames.URI);
                String tagdir = directive.value(JspDirectiveNames.TAGDIR);
                if (prefix == null || prefix.isEmpty()) continue;
                if (uri != null && !uri.isEmpty()) {
                    result.putIfAbsent(prefix, uri);
                } else if (tagdir != null && !tagdir.isEmpty()) {
                    result.putIfAbsent(prefix, TAGDIR_MARK + tagdir);
                }
            } else if (JspDirectiveNames.INCLUDE.equals(name)) {
                String path = directive.value(JspDirectiveNames.FILE);
                VirtualFile included = path == null ? null : JspWeb.find(file, path);
                PsiFile psi = included == null || included.isDirectory() ? null : jsp.getManager().findFile(included);
                MoaJspFile includedJsp = JspWeb.jspFile(psi);
                if (includedJsp != null) collect(includedJsp, result, visited, depth + 1);
            }
        }
    }

    private static @Nullable Lib tagdir(PsiFile file, String path) {
        VirtualFile dir = JspWeb.find(JspWeb.virtualFile(file), path);
        PsiDirectory directory = dir == null || !dir.isDirectory() ? null : file.getManager().findDirectory(dir);
        if (directory == null) return null;
        return CachedValuesManager.getCachedValue(directory, () -> {
            Map<String, Tld.Tag> tags = new LinkedHashMap<>();
            for (VirtualFile child : directory.getVirtualFile().getChildren()) {
                String extension = child.getExtension();
                if (child.isDirectory() || extension == null || !TAG_FILE_EXTENSIONS.contains(extension)) continue;
                String name = child.getNameWithoutExtension();
                try {
                    tags.put(name, Tld.tagFile(name, VfsUtilCore.loadText(child)));
                } catch (IOException e) {
                    LOG.info("태그 파일을 못 읽음: " + child.getPath(), e);
                }
            }
            Lib lib = new Lib(new Tld("", List.of(), tags), null);
            return CachedValueProvider.Result.create(lib, PsiModificationTracker.MODIFICATION_COUNT);
        });
    }

    private static @NotNull Index index(@NotNull Project project) {
        return CachedValuesManager.getManager(project).getCachedValue(project, () -> CachedValueProvider.Result.create(build(project),
                ProjectRootManager.getInstance(project), VirtualFileManager.VFS_STRUCTURE_MODIFICATIONS,
                DumbService.getInstance(project).getModificationTracker()));
    }

    // shortcut: TLD 파일의 안쪽 글만 고치면 다시 읽지 않는다(파일이 생기거나 없어지거나 라이브러리가 바뀔 때만 다시 읽음), 프로젝트에서 TLD 를 자주 고치게 되면 파일 내용 변경도 본다.
    private static Index build(Project project) {
        Map<String, Lib> byUri = new HashMap<>();
        Map<String, Lib> byShortName = new HashMap<>();
        Map<VirtualFile, Lib> byFile = new HashMap<>();
        for (String name : BUNDLED) {
            try (InputStream in = JspTaglibs.class.getResourceAsStream(BUNDLED_PATH + name + "." + TLD_EXTENSION)) {
                if (in != null) register(new Lib(Tld.parse(in), null), byUri, byShortName);
            } catch (IOException e) {
                LOG.warn("곁들인 태그 설명을 못 읽음: " + name, e);
            }
        }
        // 색인을 만드는 중에는 파일 이름으로 찾을 수 없다. 끝나면 다시 만든다.
        if (DumbService.isDumb(project)) return new Index(byUri, byShortName, byFile);
        Map<String, Lib> fileUris = new HashMap<>();
        Map<String, Lib> fileShortNames = new HashMap<>();
        List<VirtualFile> files = new ArrayList<>(FilenameIndex.getAllFilesByExt(project, TLD_EXTENSION, GlobalSearchScope.allScope(project)));
        files.sort((a, b) -> a.getPath().compareTo(b.getPath()));
        for (VirtualFile file : files) {
            try (InputStream in = file.getInputStream()) {
                Lib lib = new Lib(Tld.parse(in), file);
                byFile.put(file, lib);
                register(lib, fileUris, fileShortNames);
            } catch (IOException | RuntimeException e) {
                LOG.info("TLD 를 못 읽음: " + file.getPath(), e);
            }
        }
        byUri.putAll(fileUris);
        byShortName.putAll(fileShortNames);
        return new Index(byUri, byShortName, byFile);
    }

    /** 같은 uri · 줄임 이름이 여럿이면 먼저 온 것을 둔다. */
    private static void register(Lib lib, Map<String, Lib> byUri, Map<String, Lib> byShortName) {
        for (String uri : lib.tld().uris()) {
            byUri.putIfAbsent(uri, lib);
        }
        if (!lib.tld().shortName().isEmpty()) byShortName.putIfAbsent(lib.tld().shortName(), lib);
    }
}
