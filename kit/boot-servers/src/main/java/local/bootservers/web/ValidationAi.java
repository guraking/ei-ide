package local.bootservers.web;

import local.bootservers.MoaAiText;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * 입력 검증 작업대의 AI 두 가지가 AI 에 보내는 글과 답 읽기(IntelliJ 클래스 없음).
 * 「말로 조건 만들기」 는 작업대 조건 목록 안에서만 골라 부르기 줄로 답하게 하고, 목록에 없는 이름은 버린다.
 * 「시험 값 더 만들기」 는 조건 파일의 「통과 | 값」 · 「실패 | 값」 줄로 답하게 한다.
 */
public final class ValidationAi {

    static final String FIELD_HEAD = "@칸 ";
    /** AI 가 시험 값을 이만큼까지만 받아 쓴다. */
    static final int MAX_SAMPLES = 30;

    public static final String RULES_SYSTEM = """
            너는 화면 입력 검증 조건을 고르는 도우미다. 사용자가 말로 설명한 칸의 검증을, 주어진 조건 목록 안의 함수만 불러서 만든다.
            규칙:
            - 목록에 있는 함수 이름만 쓴다. 목록에 없는 함수를 만들지 않는다.
            - 한 줄에 함수 부르기 하나: 이름(인자). 인자는 자바스크립트 값(글은 작은따옴표, 배열 [ ], 정규식 /…/)으로 쓴다.
            - 필수면 맨 앞에 required 계열을 둔다. 안내 문구 인자는 넣지 않는다(기본 안내를 쓴다).
            - 첫 줄에 칸 이름을 「@칸 영문카멜이름」 으로 쓴다(예: @칸 partNo).
            - 형식이 목록 조건으로 안 되면 pattern(/정규식/, '예시') 를 쓴다.
            답 모양: 위 줄들만. 설명 · 코드 블록 · 번호를 붙이지 않는다.
            """;

    public static final String SAMPLES_SYSTEM = """
            너는 입력 검증 시험 값을 만드는 도우미다. 주어진 검증 조건에 걸리는지 확인할 시험 값을 만든다.
            규칙:
            - 한 줄에 하나: 「통과 | 값」 또는 「실패 | 값」. 통과 · 실패는 조건 코드대로 예상한 결과다.
            - 값은 화면 입력 칸에 친 글 그대로 쓴다. 따옴표로 감싸지 않는다.
            - 숫자 · 배열 · 객체 · null 처럼 글이 아닌 값은 앞에 = 를 붙여 자바스크립트로 쓴다(예: =['A', 'B'], =null, =1200).
            - 공백만 있는 값은 =' ' 처럼 쓴다. 긴 글은 ='가'.repeat(67) 처럼 쓴다.
            - 경계 값을 고른다: 한도 바로 안 · 바로 밖, 빈 값, 공백, 없는 날짜, 형식이 살짝 틀린 값, 전각 · 이모지 같은 섞인 글자.
            - 이미 있는 시험 값과 같은 값은 쓰지 않는다. 15~20줄.
            답 모양: 위 줄들만. 설명 · 코드 블록 · 번호를 붙이지 않는다.
            """;

    /** 「말로 조건 만들기」 답: 칸 이름(없으면 null) · 부르기 · 목록에 없어 버린 이름. */
    public record RulesAnswer(@Nullable String field, List<ValidationCatalog.Call> calls, List<String> unknown) {
    }

    private ValidationAi() {
    }

    public static String rulesQuestion(String want, ValidationCatalog catalog) {
        StringBuilder sb = new StringBuilder();
        sb.append("만들 검증: ").append(want.strip()).append("\n\n조건 목록(이름(매개변수) — 뜻):\n");
        for (ValidationCatalog.Rule r : catalog.rules()) {
            sb.append(r.name()).append(signatureWithoutMessage(r)).append(" — ").append(r.title()).append('\n');
        }
        return sb.toString();
    }

    /** 매개변수 글에서 message 를 뺀 것. 안내 인자를 넣지 말라는 규칙과 맞춘다. */
    static String signatureWithoutMessage(ValidationCatalog.Rule r) {
        String inner = r.signature().substring(1, r.signature().length() - 1);
        List<String> params = ValidationCatalog.splitArgs(inner);
        List<String> keep = new ArrayList<>();
        for (String p : params) {
            if (!p.startsWith("message")) {
                keep.add(p);
            }
        }
        return "(" + String.join(", ", keep) + ")";
    }

    /** 답 읽기. 부르기가 하나도 없으면 null. 안 읽히는 줄은 버린다. */
    public static @Nullable RulesAnswer rules(@Nullable String answer, ValidationCatalog catalog) {
        String body = MoaAiText.code(answer);
        if (body == null) {
            return null;
        }
        String field = null;
        List<ValidationCatalog.Call> calls = new ArrayList<>();
        List<String> unknown = new ArrayList<>();
        for (String raw : body.split("\\R")) {
            String line = stripListMark(raw.strip());
            if (line.endsWith(",") || line.endsWith(";")) {
                line = line.substring(0, line.length() - 1).strip();
            }
            if (line.startsWith(FIELD_HEAD)) {
                String f = line.substring(FIELD_HEAD.length()).strip();
                field = ValidationCatalog.fieldName(f).equals(f) ? f : null;
                continue;
            }
            ValidationCatalog.Call call = ValidationCatalog.parseCall(line);
            if (call == null) {
                continue;
            }
            if (catalog.rule(call.name()) == null) {
                unknown.add(call.name());
            } else {
                calls.add(call);
            }
        }
        return calls.isEmpty() ? null : new RulesAnswer(field, calls, unknown);
    }

    public static String samplesQuestion(String code, String field, List<String> existing, String form) {
        StringBuilder sb = new StringBuilder();
        sb.append("칸 이름: ").append(ValidationCatalog.fieldName(field)).append('\n');
        if (form != null && !form.isBlank()) {
            sb.append("다른 칸 값(form): ").append(form.strip()).append('\n');
        }
        sb.append("\n검증 코드:\n```javascript\n").append(code.strip()).append("\n```\n");
        if (!existing.isEmpty()) {
            sb.append("\n이미 있는 시험 값:\n");
            for (String v : existing) {
                sb.append(v).append('\n');
            }
        }
        return sb.toString();
    }

    /** 시험 값 답 읽기: 「통과 | 값」 · 「실패 | 값」 줄만, 이미 있는 값 · 같은 값은 뺀다. 최대 MAX_SAMPLES 개. */
    public static List<ValidationCatalog.Sample> samples(@Nullable String answer, List<String> existing) {
        List<ValidationCatalog.Sample> out = new ArrayList<>();
        String body = MoaAiText.code(answer);
        if (body == null) {
            return out;
        }
        List<String> seen = new ArrayList<>(existing);
        for (String raw : body.split("\\R")) {
            String line = stripListMark(raw.strip());
            int bar = line.indexOf('|');
            if (bar < 0) {
                continue;
            }
            String kind = line.substring(0, bar).strip();
            if (!kind.equals("통과") && !kind.equals("실패")) {
                continue;
            }
            String value = line.substring(bar + 1);
            value = value.startsWith(" ") ? value.substring(1) : value;
            if (seen.contains(value)) {
                continue;
            }
            seen.add(value);
            out.add(new ValidationCatalog.Sample(kind.equals("통과"), value));
            if (out.size() >= MAX_SAMPLES) {
                break;
            }
        }
        return out;
    }

    /** 「- 」 · 「1. 」 같은 목록 머리를 뗀다. */
    private static String stripListMark(String line) {
        return line.replaceFirst("^(?:[-*•]\\s+|\\d{1,3}[.)]\\s+)", "");
    }
}
