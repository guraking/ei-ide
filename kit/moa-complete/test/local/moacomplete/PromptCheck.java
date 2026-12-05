package local.moacomplete;

import java.util.List;

/** Prompt · Related 자체 점검(IntelliJ 없이 돈다). 실패하면 1 로 끝난다. */
public final class PromptCheck {
    private static int failures;

    public static void main(String[] args) {
        checkBuild();
        checkPrefixAnchor();
        checkSuffixEnd();
        checkMultiline();
        checkTidy();
        checkContextBudget();
        checkRelated();
        if (failures > 0) {
            System.out.println("실패 " + failures + "개");
            System.exit(1);
        }
        System.out.println("PromptCheck 통과");
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            failures++;
            System.out.println("실패: " + what);
        }
    }

    private static void checkBuild() {
        String text = "class A {\n    int x = <|fim_pad|>;\n}\n";
        int offset = text.indexOf("<|fim_pad|>");
        Prompt.Built b = Prompt.build("proj", "src/A.java", text, offset,
                List.of(new Prompt.ContextFile("src/B.java", "class B {}\n")), false);
        check(b.prompt().startsWith("<|repo_name|>proj\n<|file_sep|>src/B.java\nclass B {}\n<|file_sep|>src/A.java\n<|fim_prefix|>"), "형식 머리: " + b.prompt());
        check(b.prompt().endsWith("<|fim_middle|>"), "형식 끝");
        // 사용자 글 안의 특수 토큰 모양은 깨져야 한다
        check(b.prompt().contains("< |fim_pad|>") && !b.prompt().contains("<|fim_pad|>"), "특수 토큰 깨기");
        check(b.lineSuffix().equals("< |fim_pad|>;".replace("< |", "<|")), "줄 뒤 글: " + b.lineSuffix());
        try {
            Prompt.build("p", "a", "abc", 4, List.of(), true);
            check(false, "글 밖 커서는 거절");
        } catch (IllegalArgumentException expected) {
            // 기대한 대로
        }
        Prompt.Built empty = Prompt.build("p", "a", "", 0, List.of(), true);
        check(empty.multiline() && empty.prompt().endsWith("<|fim_prefix|><|fim_suffix|><|fim_middle|>"), "빈 파일");
    }

    private static void checkPrefixAnchor() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 400; i++) {
            sb.append("line ").append(i).append(" some text here\n");
        }
        String text = sb.toString();
        check(Prompt.prefixStart(text, 100) == 0, "짧으면 처음부터");
        int a = Prompt.prefixStart(text, 6000);
        int b = Prompt.prefixStart(text, 6001);
        int c = Prompt.prefixStart(text, 6000 + Prompt.PREFIX_STEP);
        check(a == b, "한 칸 안에서는 시작 자리가 같다");
        check(c > a, "한 칸을 넘으면 시작 자리가 바뀐다");
        check(a == 0 || text.charAt(a - 1) == '\n', "시작은 줄 머리");
        check(6000 - a <= Prompt.PREFIX_CHARS && 6000 - a > Prompt.PREFIX_CHARS - Prompt.PREFIX_STEP - 40, "길이 범위: " + (6000 - a));
        // 줄바꿈 없는 긴 한 줄: 격자 자리에서 그대로 자른다
        String flat = "x".repeat(5000);
        int f = Prompt.prefixStart(flat, 4000);
        check(f > 0 && f < 4000 && 4000 - f <= Prompt.PREFIX_CHARS, "줄 없는 글");
    }

    private static void checkSuffixEnd() {
        String text = "abc\n" + "y".repeat(1000);
        check(Prompt.suffixEnd(text, 0) == 4, "뒤 글은 줄 끝에서 자름");
        check(Prompt.suffixEnd("abc", 1) == 3, "짧으면 끝까지");
        String flat = "z".repeat(1000);
        check(Prompt.suffixEnd(flat, 0) == Prompt.SUFFIX_CHARS, "줄 없는 긴 글");
    }

    private static void checkMultiline() {
        String text = "void f() {\n    \n}\n";
        int emptyLine = text.indexOf("    \n") + 4;
        check(Prompt.build("p", "a", text, emptyLine, List.of(), true).multiline(), "빈 줄은 여러 줄");
        check(!Prompt.build("p", "a", text, emptyLine, List.of(), false).multiline(), "설정이 꺼지면 한 줄");
        int afterBrace = text.indexOf('{') + 1;
        check(Prompt.build("p", "a", text, afterBrace, List.of(), true).multiline(), "여는 괄호 뒤 줄 끝은 여러 줄");
        int mid = text.indexOf("f(") + 1;
        check(!Prompt.build("p", "a", text, mid, List.of(), true).multiline(), "줄 가운데는 한 줄");
    }

    private static void checkTidy() {
        Prompt.Built single = new Prompt.Built("", "", false);
        check(Prompt.tidy("foo();\nbar();", single).equals("foo();"), "한 줄만");
        check(Prompt.tidy("  \n", single).isEmpty(), "빈 글");
        check(Prompt.tidy("x = 1;   ", single).equals("x = 1;"), "끝 공백");
        Prompt.Built inCall = new Prompt.Built("", ");", false);
        check(Prompt.tidy("id);", inCall).equals("id"), "뒤 글과 겹친 꼬리: " + Prompt.tidy("id);", inCall));
        check(Prompt.tidy(");", inCall).isEmpty(), "뒤 글과 같으면 넣을 것 없음");
        check(Prompt.tidy("id", inCall).equals("id"), "겹침 없음");
        Prompt.Built multi = new Prompt.Built("", "", true);
        check(Prompt.tidy("\n    a();\n    b();\n\n", multi).equals("\n    a();\n    b();"), "여러 줄 끝 빈 줄");
        Prompt.Built multiButSuffix = new Prompt.Built("", "x", true);
        check(Prompt.tidy("a\nb", multiButSuffix).equals("a"), "뒤 글 있으면 한 줄");
        check(Prompt.tidy("a\r\nb", single).equals("a"), "CRLF");
        check(Prompt.overlap("abc)", ")") == 1 && Prompt.overlap("abc", "xyz") == 0, "overlap");
    }

    private static void checkContextBudget() {
        String big = ("field line\n").repeat(500);
        Prompt.Built b = Prompt.build("p", "a", "x", 1, List.of(
                new Prompt.ContextFile("one", big), new Prompt.ContextFile("two", big), new Prompt.ContextFile("three", big)), false);
        int contextChars = b.prompt().indexOf("<|file_sep|>a\n");
        check(contextChars < Prompt.CONTEXT_TOTAL_CHARS + 200, "다른 파일 합계 한도: " + contextChars);
        check(!b.prompt().contains("<|file_sep|>three"), "한도를 넘는 파일은 빠짐");
        check(Prompt.head("ab\ncd\nef", 5).equals("ab\n"), "머리는 줄 끝에서 자름");
        check(Prompt.head("abcdef", 3).equals("abc"), "한 줄이 길면 그대로 자름");
    }

    private static void checkRelated() {
        String java = "package a.b;\nimport java.util.List;\nimport a.b.dto.UserDto;\nimport static a.b.C.X;\nimport a.b.*;\nimport org.springframework.X;\n";
        List<String> r = Related.candidates("UserMapper.java", java);
        check(r.equals(List.of("UserMapper.xml", "a/b/dto/UserDto.java")), "자바 후보: " + r);
        check(Related.candidates("UserService.java", java).equals(List.of("a/b/dto/UserDto.java")), "매퍼 아니면 XML 없음");
        String xml = "<mapper namespace=\"a.b.UserMapper\">\n<select id=\"x\" resultType=\"a.b.dto.UserDto\" parameterType=\"java.lang.String\">\n<resultMap type=\"a.b.dto.UserDto\"/>";
        List<String> x = Related.candidates("UserMapper.xml", xml);
        check(x.equals(List.of("a/b/UserMapper.java", "a/b/dto/UserDto.java")), "XML 후보: " + x);
        check(Related.candidates("a.sql", "select 1").isEmpty(), "다른 종류는 없음");
        check(Related.fileName("a/b/C.java").equals("C.java") && Related.fileName("C.xml").equals("C.xml"), "파일 이름");
        StringBuilder many = new StringBuilder();
        for (int i = 0; i < 20; i++) {
            many.append("import p.C").append(i).append(";\n");
        }
        check(Related.candidates("X.java", many.toString()).size() == Related.MAX_CANDIDATES, "후보 수 한도");
    }
}
