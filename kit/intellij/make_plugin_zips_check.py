#!/usr/bin/env python3
"""make_plugin_zips.stock_xml 점검."""
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import make_plugin_zips as m  # noqa: E402

MOA = """<idea-plugin>
  <id>local.bootservers</id>
  <version>2026.1118.0820</version>
  <actions>
    <action id="A"><add-to-group group-id="KG.SearchMenu" anchor="last"/></action>
    <action id="B"><add-to-group group-id="KG.SourceMenu" anchor="last"/></action>
    <action id="C"><add-to-group group-id="KG.ProjectMenu" anchor="last"/></action>
    <action id="D"><add-to-group group-id="ToolsMenu" anchor="last"/></action>
    <group id="E" popup="true"><add-to-group group-id="KG.MoaMenu" anchor="last"/></group>
    <group id="F"><add-to-group group-id="KG.MoaEditorPopup" anchor="first"/></group>
    <group id="G"><add-to-group group-id="KG.MoaProjectPopup" anchor="last"/></group>
    <group id="H"><add-to-group group-id="KG.MoaConsolePopup" anchor="last"/></group>
    <group id="I"><add-to-group group-id="KG.MoaChangesPopup" anchor="last"/></group>
  </actions>
</idea-plugin>"""

xml, version = m.stock_xml(MOA)
assert version == "2026.1118.0820", version
assert '<id>local.bootservers</id>\n  <idea-version since-build="263"/>' in xml, xml
assert "KG." not in xml, xml
assert 'group-id="FindMenuGroup"' in xml and 'group-id="CodeMenu"' in xml and xml.count('group-id="ToolsMenu"') == 3, xml
for stock in ("EditorPopupMenu", "ProjectViewPopupMenu", "ConsoleView.PopupMenu", "ChangesViewPopupMenu"):
    assert f'group-id="{stock}"' in xml, stock

for bad in (xml, MOA.replace("<version>2026.1118.0820</version>", "")):
    try:
        m.stock_xml(bad)
        raise AssertionError("멈춰야 함: " + bad[:80])
    except SystemExit:
        pass
import tempfile  # noqa: E402

assert m.extra_files("ei-db") == []
with tempfile.TemporaryDirectory() as tmp:
    base = Path(tmp)
    (base / "bin").mkdir()
    (base / "bin" / "e.exe").write_bytes(b"x")
    try:
        m.extra_files("moa-complete", base)
        raise AssertionError("model 폴더가 없으면 멈춰야 함")
    except SystemExit:
        pass
    (base / "model" / "sub").mkdir(parents=True)
    (base / "model" / "sub" / "m.gguf").write_bytes(b"y")
    names = [arc for _, arc in m.extra_files("moa-complete", base)]
    assert names == ["moa-complete/bin/e.exe", "moa-complete/model/sub/m.gguf"], names
print("make_plugin_zips_check 통과")
