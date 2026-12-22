#!/usr/bin/env python3
"""make_tool_zips 점검: zip 모양, 빠진 파일 · 좁은 판이면 건너뛰기, kinggura-sync 상수와 같은지."""
import io
import sys
import tempfile
import zipfile
import xml.etree.ElementTree as ET
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import make_tool_zips as m  # noqa: E402

XML = '<idea-plugin>\n<id>Subversion</id>\n<version>263.9005.7</version>\n<idea-version since-build="{}" until-build="263.*" />\n</idea-plugin>'


def skips(job):
    try:
        job()
    except m.Skip:
        return
    raise AssertionError("건너뛰어야 함")


with tempfile.TemporaryDirectory() as work:
    work = Path(work)
    out = work / "out"
    out.mkdir()
    for folder, plugin_id, name, version, _, inside, needed, description in m.TOOLS:
        source = work / folder
        for n in needed:
            (source / n).parent.mkdir(parents=True, exist_ok=True)
            (source / n).write_text("x")
        target = m.tool_zip(out, folder, plugin_id, name, version, source, inside, needed, description)
        assert target.name == f"{folder}-{version}.zip", target
        with zipfile.ZipFile(target) as z:
            names = z.namelist()
            assert {n.split("/")[0] for n in names} == {folder}, names
            assert all(f"{folder}/{inside}/{Path(n).as_posix()}" in names for n in needed), names
            with zipfile.ZipFile(io.BytesIO(z.read(f"{folder}/lib/{folder}.jar"))) as jar:
                root = ET.fromstring(jar.read(m.PLUGIN_XML))
        assert root.findtext("id") == plugin_id and root.findtext("version") == version
        assert root.find("idea-version").attrib == {"since-build": m.SINCE_BUILD}
        (source / needed[0]).unlink()
        skips(lambda: m.tool_zip(out, folder, plugin_id, name, version, source, inside, needed, description))

    dist = work / "dist" / "plugins" / m.SVN_PLUGIN
    (dist / "lib").mkdir(parents=True)
    license_file = work / "LICENSE.txt"
    skips(lambda: m.svn_plugin_zip(out, [dist], [license_file]))
    for since, ok in (("263.9005", True), ("263.9005.7", False)):
        with zipfile.ZipFile(dist / "lib" / f"{m.SVN_PLUGIN}.jar", "w") as jar:
            jar.writestr(m.PLUGIN_XML, XML.format(since))
        license_file.unlink(missing_ok=True)
        skips(lambda: m.svn_plugin_zip(out, [dist], [license_file]))
        license_file.write_text("Apache")
        if not ok:
            skips(lambda: m.svn_plugin_zip(out, [dist], [license_file]))
            continue
        target = m.svn_plugin_zip(out, [work / "none", dist], [license_file])
        assert target.name == "vcs-svn-263.9005.7.zip", target
        with zipfile.ZipFile(target) as z:
            assert sorted(z.namelist()) == ["vcs-svn/LICENSE.txt", "vcs-svn/lib/vcs-svn.jar"], z.namelist()
    assert not list(out.glob("*.part"))

# id · 폴더 · 안쪽 경로가 플러그인 코드의 상수와 같은지.
code = "".join((m.KIT / "sync" / f).read_text(encoding="utf-8") for f in ("ToolPlugins.java", "GradleToolHome.java"))
for folder, plugin_id, *_ in m.TOOLS:
    assert f'"{plugin_id}"' in code, plugin_id
for part in ('"/moa-git/" + GIT_EXE', '"git/cmd/git.exe"', '"/moa-svn/" + SVN_EXE', '"svn/bin/svn.exe"', 'Path.of("moa-gradle", GRADLE_DIR)',
             'GRADLE_DIR = "gradle"'):
    assert part in code, part
print("make_tool_zips_check 통과")
