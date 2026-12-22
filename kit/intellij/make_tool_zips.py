#!/usr/bin/env python3
"""Moa 에 들어 있는 Git · SVN · Gradle 을 IntelliJ IDEA 에 「디스크에서 플러그인 설치」로 넣을 zip 으로 묶는다. Moa 본체는 바꾸지 않는다.

make_plugin_zips.py 가 우리 플러그인 zip 을 만든 뒤 부른다(make). 따로 돌릴 때: python kit\\intellij\\make_tool_zips.py <넣을 폴더>

  moa-git-<판>.zip     bundled-plugins/kinggura-sync/git (MinGit, kit/mingit)
  moa-svn-<판>.zip     bundled-plugins/kinggura-sync/svn (VisualSVN 명령줄 도구)
  moa-gradle-<판>.zip  bundled-plugins/boot-servers/gradle (Gradle 9 대 · 8 대, kit/gradle)
  vcs-svn-<판>.zip     방금 빌드한 IntelliJ Subversion 플러그인. 정식 IntelliJ 에는 들어 있지 않다.
Maven 은 정식 IntelliJ 에 플러그인과 Maven 3 이 들어 있어 묶지 않는다.

도구 zip 은 코드 없이 plugin.xml 만 든 jar 와 도구 폴더다. 설정에 넣는 일은 kinggura-sync 의 ToolPlugins · GradleToolHome 이 한다
(플러그인 id · 폴더 이름 · 폴더 안 경로가 그쪽 상수와 같아야 한다).
원본 폴더가 없거나 묶다 실패한 zip 은 까닭을 찍고 건너뛴다. 나머지는 만든다.
"""
import re
import sys
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
KIT = ROOT / "kit"
sys.path[:0] = [str(KIT / "mingit"), str(KIT / "gradle")]
import apply_gradle  # noqa: E402
import apply_mingit  # noqa: E402
from make_plugin_zips import SINCE_BUILD, VERSION  # noqa: E402

SVN = ROOT / "bundled-plugins" / "kinggura-sync" / "svn"
# bundled-plugins/kinggura-sync/svn 에 넣은 VisualSVN Apache Subversion 명령줄 도구의 판. 그 폴더를 바꾸면 같이 바꾼다.
SVN_VERSION = "1.15.0"
# 도구 zip: (플러그인 폴더, id, 보이는 이름, 판, 원본 폴더, zip 안 폴더, 있어야 하는 파일, 설명)
TOOLS = [
    ("moa-git", "moa.tools.git", "Moa Git (MinGit)", apply_mingit.VERSION, apply_mingit.TARGET, "git",
     [str(p) for p in apply_mingit.CHECK_EXES] + ["LICENSE.txt"],
     "Git for Windows (MinGit), GPL v2. Source: https://github.com/git-for-windows/git"),
    ("moa-svn", "moa.tools.svn", "Moa SVN (command line)", SVN_VERSION, SVN, "svn",
     ["bin/svn.exe", "Licenses"],
     "Apache Subversion command line tools built by VisualSVN, Apache License 2.0. Source: https://subversion.apache.org"),
    ("moa-gradle", "moa.tools.gradle", "Moa Gradle", next(iter(apply_gradle.VERSIONS)), apply_gradle.TARGET, "gradle",
     [str(p) for p in apply_gradle.CHECK_FILES] + [f"gradle-{v}/LICENSE" for v in apply_gradle.VERSIONS],
     "Gradle " + ", ".join(apply_gradle.VERSIONS) + ", Apache License 2.0. Source: https://github.com/gradle/gradle"),
]
SOURCE = ROOT / "intellij-community"
SVN_PLUGIN = "vcs-svn"
SVN_PLUGIN_DIRS = [SOURCE / "out" / "idea-ce" / dist / "plugins" / SVN_PLUGIN for dist in ("dist.all", "dist.win.x64")]
# Subversion 플러그인은 Apache License 2.0 이라 라이선스 글을 같이 넣는다.
SVN_PLUGIN_LICENSES = [SOURCE / "LICENSE.txt", SOURCE / "NOTICE.txt"]
PLUGIN_XML = "META-INF/plugin.xml"
# 정식 IntelliJ 의 판(263.9005.84 꼴)에 설치되려면 since-build 가 우리 빌드 번호(263.9005.N)까지 좁혀져 있으면 안 된다.
WIDE_SINCE = re.compile(r'<idea-version since-build="\d+(\.\d+)?"')


class Skip(Exception):
    """이 zip 은 만들지 않는다."""


def tool_xml(plugin_id, name, version, description):
    return f"""<idea-plugin>
  <id>{plugin_id}</id>
  <idea-version since-build="{SINCE_BUILD}"/>
  <version>{version}</version>
  <name>{name}</name>
  <vendor>Moa IDE</vendor>
  <description><![CDATA[{description}<br/>Used by the Moa Synchronize plugin.]]></description>
  <depends>com.intellij.modules.platform</depends>
</idea-plugin>
"""


def write_zip(target, fill):
    """target 을 임시 이름으로 다 쓴 뒤 제 이름으로 바꾼다. 실패하면 반쯤 쓴 zip 을 남기지 않는다."""
    part = target.with_name(target.name + ".part")
    try:
        with zipfile.ZipFile(part, "w", zipfile.ZIP_DEFLATED) as z:
            fill(z)
        part.replace(target)
    finally:
        part.unlink(missing_ok=True)


def add_folder(z, folder, prefix):
    for f in sorted(folder.rglob("*")):
        if f.is_file():
            z.write(f, f"{prefix}/{f.relative_to(folder).as_posix()}")


def tool_zip(out, folder, plugin_id, name, version, source, inside, needed, description):
    missing = [n for n in needed if not (source / n).exists()]
    if missing:
        raise Skip(f"{source} 에 없습니다: {', '.join(missing)}")

    def fill(z):
        with z.open(f"{folder}/lib/{folder}.jar", "w") as jar, zipfile.ZipFile(jar, "w", zipfile.ZIP_DEFLATED) as j:
            j.writestr(PLUGIN_XML, tool_xml(plugin_id, name, version, description))
        add_folder(z, source, f"{folder}/{inside}")

    target = out / f"{folder}-{version}.zip"
    write_zip(target, fill)
    return target


def svn_plugin_zip(out, dirs=None, licenses=None):
    source = next((d for d in dirs or SVN_PLUGIN_DIRS if (d / "lib" / f"{SVN_PLUGIN}.jar").is_file()), None)
    if source is None:
        raise Skip("빌드 결과에 Subversion 플러그인이 없습니다(build-windows.bat 빌드 뒤에 만듭니다).")
    licenses = licenses or SVN_PLUGIN_LICENSES
    missing = [str(p) for p in licenses if not p.is_file()]
    if missing:
        raise Skip(f"라이선스 파일이 없습니다: {', '.join(missing)}")
    with zipfile.ZipFile(source / "lib" / f"{SVN_PLUGIN}.jar") as jar:
        xml = jar.read(PLUGIN_XML).decode("utf-8")
    version = VERSION.search(xml)
    if version is None or not WIDE_SINCE.search(xml):
        raise Skip("Subversion 플러그인의 plugin.xml 이 정식 IntelliJ 판에 설치되는 모양이 아닙니다.")

    def fill(z):
        add_folder(z, source, SVN_PLUGIN)
        for license_file in licenses:
            z.write(license_file, f"{SVN_PLUGIN}/{license_file.name}")

    target = out / f"{SVN_PLUGIN}-{version.group(1)}.zip"
    write_zip(target, fill)
    return target


def make(out):
    """도구 zip 넷을 만든다. 만들지 못한 것의 수를 돌려준다."""
    out.mkdir(parents=True, exist_ok=True)
    failed = 0
    jobs = [(tool[0], lambda tool=tool: tool_zip(out, *tool)) for tool in TOOLS] + [(SVN_PLUGIN, lambda: svn_plugin_zip(out))]
    for name, job in jobs:
        try:
            print(f"만듦: {job()}")
        except (Skip, OSError, zipfile.BadZipFile, KeyError) as e:
            failed += 1
            print(f"건너뜀: {name} - {e}")
    return failed


def main():
    if len(sys.argv) != 2:
        raise SystemExit(__doc__)
    if make(Path(sys.argv[1]).resolve()):
        raise SystemExit(1)


if __name__ == "__main__":
    main()
