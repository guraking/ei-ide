#!/usr/bin/env python3
"""make_plugin_zips.stock_xml 점검."""
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import make_plugin_zips as m  # noqa: E402

MOA = """<idea-plugin>
  <id>local.bootservers</id>
  <version>2026.1118.0820</version>
  <depends>com.intellij.java</depends>
  <depends optional="true" config-file="moa-jsp.xml">com.intellij.modules.xml</depends>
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

assert "moa-jsp.xml" not in xml and "<depends>com.intellij.java</depends>\n  <actions>" in xml, xml

for bad in (xml, MOA.replace("<version>2026.1118.0820</version>", ""),
            MOA.replace('<depends optional="true" config-file="moa-jsp.xml">', '<depends config-file="moa-jsp.xml" optional="true">')):
    try:
        m.stock_xml(bad)
        raise AssertionError("멈춰야 함: " + bad[:80])
    except SystemExit:
        pass
# 선택 의존 xml(kinggura-sync-maven.xml)의 Moa 메뉴도 jar 에서 바뀐다. plugin.xml 이 아닌 다른 파일은 그대로.
import tempfile, zipfile  # noqa: E401,E402
with tempfile.TemporaryDirectory() as tmp:
    src, out = Path(tmp) / "a.jar", Path(tmp) / "b.jar"
    with zipfile.ZipFile(src, "w") as z:
        z.writestr("META-INF/plugin.xml", MOA)
        z.writestr("META-INF/kinggura-sync-maven.xml", '<action id="P"><add-to-group group-id="KG.MoaMenu" anchor="after" relative-to-action="X"/></action>')
        z.writestr("messages/a.properties", 'group-id="KG.MoaMenu"')
    assert m.stock_jar(src, out) == "2026.1118.0820"
    with zipfile.ZipFile(out) as z:
        assert 'group-id="ToolsMenu"' in z.read("META-INF/kinggura-sync-maven.xml").decode("utf-8")
        assert z.read("messages/a.properties").decode("utf-8") == 'group-id="KG.MoaMenu"'
print("make_plugin_zips_check 통과")
