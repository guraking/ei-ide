// 예제의 TypeScript 코드에서 타입만 지워 JavaScript 코드로 바꾼다. 줄 모양과 주석은 그대로 둔다.
module.exports = (ts, sfc) => {
  const K = ts.SyntaxKind;
  const PROP = { [K.StringKeyword]: 'String', [K.NumberKeyword]: 'Number', [K.BooleanKeyword]: 'Boolean', [K.ArrayType]: 'Array', [K.TupleType]: 'Array', [K.FunctionType]: 'Function' };

  function strip(code, tsx) {
    const src = ts.createSourceFile(tsx ? 'a.tsx' : 'a.ts', code, ts.ScriptTarget.Latest, true, tsx ? ts.ScriptKind.TSX : ts.ScriptKind.TS);
    if (src.parseDiagnostics.length) throw new Error(ts.flattenDiagnosticMessageText(src.parseDiagnostics[0].messageText, ' '));
    const edits = [];
    const cut = (from, to, text = '') => edits.push([from, to, text]);
    const angle = list => cut(list.pos - 1, code.indexOf('>', list.end) + 1);
    const types = new Map();
    src.statements.forEach(s => { if (ts.isInterfaceDeclaration(s) || ts.isTypeAliasDeclaration(s)) types.set(s.name.text, s); });

    function members(type) {
      if (ts.isTypeLiteralNode(type)) return [...type.members];
      const found = ts.isTypeReferenceNode(type) && types.get(type.typeName.getText());
      if (!found) throw new Error('이 파일에 없는 props · emits 타입: ' + type.getText());
      if (ts.isTypeAliasDeclaration(found)) return members(found.type);
      const parents = (found.heritageClauses ?? []).flatMap(h => [...h.types]).flatMap(t => [...types.get(t.expression.getText()).members]);
      return [...parents, ...found.members];
    }
    function runtime(type) {
      if (ts.isParenthesizedTypeNode(type)) return runtime(type.type);
      if (ts.isLiteralTypeNode(type)) return type.literal.kind === K.StringLiteral ? 'String' : type.literal.kind === K.NumericLiteral ? 'Number' : /true|false/.test(type.getText()) ? 'Boolean' : 'null';
      if (ts.isUnionTypeNode(type)) {
        const all = [...new Set(type.types.filter(t => t.kind !== K.UndefinedKeyword).map(runtime))];
        return all.length === 1 ? all[0] : `[${all.join(', ')}]`;
      }
      if (ts.isTypeReferenceNode(type)) {
        const name = type.typeName.getText();
        if (['Date', 'Set', 'Map', 'Promise', 'File'].includes(name)) return name;
        if (['Array', 'ReadonlyArray'].includes(name)) return 'Array';
        const own = types.get(name);
        if (own && ts.isTypeAliasDeclaration(own) && !ts.isTypeLiteralNode(own.type)) return runtime(own.type);
      }
      return PROP[type.kind] ?? 'Object';
    }
    function props(type, defaults) {
      const fallback = new Map((defaults?.properties ?? []).map(p => [p.name.getText(), p.initializer ? p.initializer.getText() : p.name.getText()]));
      const rows = members(type).map(m => {
        const name = m.name.getText();
        const kind = ts.isMethodSignature(m) ? 'Function' : runtime(m.type);
        if (fallback.has(name)) return `  ${name}: { type: ${kind}, default: ${fallback.get(name)} },`;
        return m.questionToken ? `  ${name}: ${kind},` : `  ${name}: { type: ${kind}, required: true },`;
      });
      return `defineProps({\n${rows.join('\n')}\n})`;
    }
    const emits = type => `defineEmits([${members(type).map(m => {
      const name = m.name ?? m.parameters[0].type.literal;
      return ts.isStringLiteral(name) ? name.getText() : `'${name.getText()}'`;
    }).join(', ')}])`;
    const macro = (n, name) => ts.isCallExpression(n) && n.expression.getText() === name && n.typeArguments;

    function visit(n) {
      if (ts.isExpressionStatement(n) && macro(n.expression, 'defineSlots')) return cut(n.getFullStart(), n.end);
      if (macro(n, 'defineSlots')) return cut(n.getStart(), n.end, 'useSlots()');
      if (macro(n, 'defineProps')) return cut(n.getStart(), n.end, props(n.typeArguments[0]));
      if (macro(n, 'defineModel')) {
        const type = `type: ${runtime(n.typeArguments[0])}`;
        const options = n.arguments.find(ts.isObjectLiteralExpression);
        const first = options?.properties[0];
        angle(n.typeArguments);
        if (first) cut(first.getStart(), first.getStart(), `${type}, `);
        else if (options) cut(options.getStart(), options.end, `{ ${type} }`);
        else cut(n.end - 1, n.end - 1, `${n.arguments.length ? ', ' : ''}{ ${type} }`);
        return n.arguments.forEach(visit);
      }
      if (macro(n, 'defineEmits')) return cut(n.getStart(), n.end, emits(n.typeArguments[0]));
      if (ts.isCallExpression(n) && n.expression.getText() === 'withDefaults') return cut(n.getStart(), n.end, props(n.arguments[0].typeArguments[0], n.arguments[1]));
      if (ts.isInterfaceDeclaration(n) || ts.isTypeAliasDeclaration(n) || (ts.isImportDeclaration(n) && n.importClause?.isTypeOnly) || (ts.isExportDeclaration(n) && n.isTypeOnly)
        || n.modifiers?.some(m => m.kind === K.DeclareKeyword)) return cut(n.getFullStart(), n.end);
      if (ts.isNamedImports(n) && n.elements.some(e => e.isTypeOnly)) {
        const keep = n.elements.filter(e => !e.isTypeOnly).map(e => e.getText());
        const clause = n.parent;
        if (keep.length) return cut(n.getStart(), n.end, `{ ${keep.join(', ')} }`);
        return clause.name ? cut(clause.name.end, n.end) : cut(clause.parent.getFullStart(), clause.parent.end);
      }
      if ((ts.isAsExpression(n) || ts.isSatisfiesExpression(n))) {
        cut(n.expression.end, n.end);
        const p = n.parent;
        if (ts.isParenthesizedExpression(p) && !ts.isArrowFunction(p.parent) && (ts.isIdentifier(n.expression) || ts.isLeftHandSideExpression(n.expression))) {
          cut(p.getStart(), p.getStart() + 1);
          cut(p.end - 1, p.end);
        }
        return visit(n.expression);
      }
      if (ts.isNonNullExpression(n)) cut(n.end - 1, n.end);
      if (n.typeParameters?.length) angle(n.typeParameters);
      if (n.typeArguments?.length) angle(n.typeArguments);
      if (n.heritageClauses) n.heritageClauses.filter(h => h.token === K.ImplementsKeyword).forEach(h => cut(h.pos, h.end));
      for (const m of n.modifiers ?? []) {
        if ([K.PrivateKeyword, K.PublicKeyword, K.ProtectedKeyword, K.ReadonlyKeyword, K.OverrideKeyword].includes(m.kind)) cut(m.getStart(), m.end + 1);
      }
      if (n.type && (ts.isVariableDeclaration(n) || ts.isParameter(n) || ts.isPropertyDeclaration(n) || ts.isFunctionLike(n))) {
        const mark = n.questionToken ?? n.exclamationToken;
        cut(mark ? mark.getStart() : n.type.pos - 1, n.type.end);
      } else if (n.questionToken && ts.isParameter(n)) cut(n.questionToken.getStart(), n.questionToken.end);
      ts.forEachChild(n, c => { if (!ts.isTypeNode(c) || ts.isExpressionWithTypeArguments(c)) visit(c); });
    }
    visit(src);
    let out = code;
    edits.sort((a, b) => b[0] - a[0] || b[1] - a[1]).forEach(([from, to, text]) => { out = out.slice(0, from) + text + out.slice(to); });
    if (/\buseSlots\(\)/.test(out) && !/import .*useSlots/.test(out)) out = /import \{([^}]*)\} from 'vue';/.test(out) ? out.replace(/import \{([^}]*?) \} from 'vue';/, "import {$1, useSlots } from 'vue';") : `import { useSlots } from 'vue';\n${out}`;
    return out.replace(/^\s*\n/, '').replace(/[ \t]+$/gm, '').replace(/\n{3,}/g, '\n\n');
  }

  function vue(code) {
    const { descriptor, errors } = sfc.parse(code);
    if (errors.length) throw errors[0];
    const blocks = [descriptor.script, descriptor.scriptSetup].filter(Boolean).sort((a, b) => b.loc.start.offset - a.loc.start.offset);
    let out = code;
    for (const b of blocks) {
      const js = strip(b.content, false).trim();
      out = out.slice(0, b.loc.start.offset) + (js ? '\n' + js + '\n' : '\n') + out.slice(b.loc.end.offset);
    }
    return out.replace(/<script setup lang="ts"(?: generic="[^"]*")?>/, '<script setup>').replace('<script lang="ts">', '<script>').replace(/<script(?: setup)?>\s*<\/script>\n*/g, '');
  }

  return files => files.map(f => f.name.endsWith('.vue') ? { name: f.name, text: vue(f.text) }
    : /\.tsx?$/.test(f.name) ? { name: f.name.replace(/\.ts(x?)$/, '.js$1'), text: strip(f.text, f.name.endsWith('x')).trim() } : f).filter(f => f.text);   // 타입만 있는 파일은 JavaScript 에 없다
};
