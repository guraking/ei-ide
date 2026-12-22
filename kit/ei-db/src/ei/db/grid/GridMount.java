package ei.db.grid;

import ei.db.grid.GridExamples.Button;
import ei.db.grid.GridExamples.Example;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** 예제를 화면에 붙이는 코드까지 만든다. columnDefs · gridOptions 는 같고 붙이는 부분만 React · Vue · JSP 가 다르다. IntelliJ 클래스에 기대지 않는다. */
public final class GridMount {
  private GridMount() {}

  public enum Target {
    CODE("코드만", "js"), REACT("React", "jsx"), VUE("Vue", "vue"), JSP("JSP", "html");

    public final String label;
    public final String extension;

    Target(String label, String extension) {
      this.label = label;
      this.extension = extension;
    }
  }

  private static final String HEIGHT = "400px";
  private static final String INDENT = "  ";
  private static final Pattern GRID_API = Pattern.compile("\\bgridApi\\b");

  public static String text(Example e, Target target) {
    return switch (target) {
      case CODE -> code(e);
      case REACT -> react(e);
      case VUE -> vue(e);
      case JSP -> jsp(e);
    };
  }

  private static String code(Example e) {
    String css = e.part(GridExamples.CSS);
    return join(e.part(GridExamples.FUNCTIONS), e.part(GridExamples.COLUMNS), e.part(GridExamples.OPTIONS), e.part(GridExamples.CODE),
                css.isEmpty() ? "" : "/* CSS */\n" + css);
  }

  private static String react(Example e) {
    String functions = e.part(GridExamples.REACT_FUNCTIONS).isEmpty() ? e.part(GridExamples.FUNCTIONS) : e.part(GridExamples.REACT_FUNCTIONS);
    String code = e.part(GridExamples.CODE);
    boolean api = !code.isEmpty();
    String css = e.part(GridExamples.CSS);
    StringBuilder s = new StringBuilder();
    if (api) s.append("import { useRef } from 'react';\n");
    s.append("import { AgGridReact } from 'ag-grid-react';\n").append(modules(e)).append('\n');
    if (!css.isEmpty()) s.append("/* 이 화면이 import 하는 CSS 파일에 넣는다\n").append(css).append("\n*/\n\n");
    s.append(join(functions, e.part(GridExamples.COLUMNS), e.part(GridExamples.OPTIONS), e.part(GridExamples.ROWS)));
    s.append("\n\nexport default function PartGrid() {\n");
    if (api) s.append("  const gridRef = useRef(null);\n\n").append(indented(GRID_API.matcher(code).replaceAll("gridRef.current.api"), INDENT)).append("\n\n");
    s.append("  return (\n    <>\n");
    for (Button b : e.buttons()) {
      s.append(b.input() ? "      <input placeholder=\"" + b.label() + "\" onChange={(event) => " + b.function() + "(event.target.value)} />\n"
                         : "      <button type=\"button\" onClick={" + b.function() + "}>" + b.label() + "</button>\n");
    }
    s.append("      <div style={{ height: '" + HEIGHT + "' }}>\n        <AgGridReact").append(api ? " ref={gridRef}" : "")
        .append(" columnDefs={columnDefs} rowData={rowData}").append(e.part(GridExamples.OPTIONS).isEmpty() ? "" : " gridOptions={gridOptions}")
        .append(" />\n      </div>\n    </>\n  );\n}\n");
    return s.toString();
  }

  private static String vue(Example e) {
    String code = e.part(GridExamples.CODE);
    boolean api = !code.isEmpty();
    StringBuilder s = new StringBuilder("<script setup>\nimport { AgGridVue } from 'ag-grid-vue3';\n").append(modules(e)).append('\n');
    s.append(join(e.part(GridExamples.FUNCTIONS), e.part(GridExamples.COLUMNS), e.part(GridExamples.OPTIONS), e.part(GridExamples.ROWS)));
    if (api) s.append("\n\nlet gridApi = null;\nconst onGridReady = (event) => {\n  gridApi = event.api;\n};\n\n").append(code);
    s.append("\n</script>\n\n<template>\n");
    for (Button b : e.buttons()) {
      s.append(b.input() ? "  <input placeholder=\"" + b.label() + "\" @input=\"" + b.function() + "($event.target.value)\" />\n"
                         : "  <button type=\"button\" @click=\"" + b.function() + "\">" + b.label() + "</button>\n");
    }
    s.append("  <AgGridVue style=\"height: " + HEIGHT + "\" :columnDefs=\"columnDefs\" :rowData=\"rowData\"")
        .append(e.part(GridExamples.OPTIONS).isEmpty() ? "" : " :gridOptions=\"gridOptions\"").append(api ? " @grid-ready=\"onGridReady\"" : "")
        .append(" />\n</template>\n");
    String css = e.part(GridExamples.CSS);
    if (!css.isEmpty()) s.append("\n<style>\n").append(css).append("\n</style>\n");
    return s.toString();
  }

  private static String jsp(Example e) {
    String edition = e.paid() ? "enterprise" : "community";
    String css = e.part(GridExamples.CSS);
    StringBuilder s = new StringBuilder("<script src=\"/js/ag-grid-" + edition + ".min.js\"></script>\n");
    if (!css.isEmpty()) s.append("<style>\n").append(css).append("\n</style>\n");
    s.append('\n');
    for (Button b : e.buttons()) {
      s.append(b.input() ? "<input placeholder=\"" + b.label() + "\" oninput=\"" + b.function() + "(this.value)\">\n"
                         : "<button type=\"button\" onclick=\"" + b.function() + "()\">" + b.label() + "</button>\n");
    }
    s.append("<div id=\"partGrid\" style=\"height: " + HEIGHT + "\"></div>\n\n<script>\n");
    s.append(join(e.part(GridExamples.FUNCTIONS), e.part(GridExamples.COLUMNS), e.part(GridExamples.OPTIONS), e.part(GridExamples.ROWS)));
    s.append("\n\nconst gridApi = agGrid.createGrid(document.getElementById('partGrid'), {\n");
    if (!e.part(GridExamples.OPTIONS).isEmpty()) s.append("  ...gridOptions,\n");
    s.append("  columnDefs,\n  rowData,\n});\n");
    if (!e.part(GridExamples.CODE).isEmpty()) s.append('\n').append(e.part(GridExamples.CODE)).append('\n');
    return s.append("</script>\n").toString();
  }

  private static String modules(Example e) {
    return e.paid()
           ? "import { ModuleRegistry } from 'ag-grid-community';\nimport { AllEnterpriseModule } from 'ag-grid-enterprise';\n\nModuleRegistry.registerModules([AllEnterpriseModule]);\n"
           : "import { AllCommunityModule, ModuleRegistry } from 'ag-grid-community';\n\nModuleRegistry.registerModules([AllCommunityModule]);\n";
  }

  private static String join(String... parts) {
    List<String> out = new ArrayList<>();
    for (String p : parts) if (!p.isEmpty()) out.add(p);
    return String.join("\n\n", out);
  }

  /** 빈 줄이 아닌 줄마다 앞에 indent 를 붙인다. */
  private static String indented(String text, String indent) {
    StringBuilder s = new StringBuilder();
    for (String line : text.split("\n", -1)) {
      if (!s.isEmpty()) s.append('\n');
      s.append(line.isEmpty() ? "" : indent + line);
    }
    return s.toString();
  }
}
