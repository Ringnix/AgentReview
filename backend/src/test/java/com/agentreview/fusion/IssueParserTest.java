package com.agentreview.fusion;

import static org.assertj.core.api.Assertions.assertThat;

import com.agentreview.detector.RawIssue;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class IssueParserTest {

    private final IssueParser parser = new IssueParser(new ObjectMapper());

    @Test
    @DisplayName("解析标准对象形态")
    void shouldParseObjectForm() {
        String json = """
                {"issues":[{"file_path":"A.java","start_line":10,"category":"BUG",
                "severity":"HIGH","title":"空指针","description":"描述"}]}
                """;

        IssueParser.ParseResult result = parser.parse(json);

        assertThat(result.success()).isTrue();
        assertThat(result.items()).hasSize(1);
    }

    @Test
    @DisplayName("实测 E-02：解析裸数组形态")
    void shouldParseBareArray() {
        String json = """
                [{"file_path":"A.java","start_line":10,"category":"BUG",
                "severity":"HIGH","title":"空指针","description":"描述"}]
                """;

        IssueParser.ParseResult result = parser.parse(json);

        assertThat(result.success()).isTrue();
        assertThat(result.items()).hasSize(1);
    }

    @Test
    @DisplayName("实测 E-01：剥离 Markdown 围栏后解析")
    void shouldStripCodeFence() {
        String json = """
                ```json
                {"issues":[{"file_path":"A.java","start_line":10,"category":"BUG",
                "severity":"HIGH","title":"空指针","description":"描述"}]}
                ```
                """;

        IssueParser.ParseResult result = parser.parse(json);

        assertThat(result.success()).isTrue();
        assertThat(result.items()).hasSize(1);
    }

    @Test
    @DisplayName("实测 E-04：空内容判定为 PARSE_EMPTY")
    void shouldRejectEmptyContent() {
        assertThat(parser.parse(null).errorCode()).isEqualTo("PARSE_EMPTY");
        assertThat(parser.parse("").errorCode()).isEqualTo("PARSE_EMPTY");
        assertThat(parser.parse("   ").errorCode()).isEqualTo("PARSE_EMPTY");
    }

    @Test
    @DisplayName("非法 JSON 判定为 PARSE_INVALID")
    void shouldRejectInvalidJson() {
        assertThat(parser.parse("not json at all").errorCode()).isEqualTo("PARSE_INVALID");
        assertThat(parser.parse("{broken").errorCode()).isEqualTo("PARSE_INVALID");
    }

    @Test
    @DisplayName("找不到 issues 列表时判定为 PARSE_INVALID")
    void shouldRejectMissingIssueList() {
        assertThat(parser.parse("{\"foo\": 1}").errorCode()).isEqualTo("PARSE_INVALID");
        assertThat(parser.parse("123").errorCode()).isEqualTo("PARSE_INVALID");
    }

    @Test
    @DisplayName("兼容 results / findings / problems 键名")
    void shouldAcceptAlternativeKeys() {
        for (String key : List.of("results", "findings", "problems")) {
            String json = "{\"" + key + "\":[{\"file_path\":\"A.java\",\"start_line\":1,"
                    + "\"category\":\"BUG\",\"severity\":\"HIGH\",\"title\":\"t\",\"description\":\"d\"}]}";

            assertThat(parser.parse(json).success()).isTrue();
        }
    }

    @Test
    @DisplayName("逐条校验：缺必填字段的条目被丢弃")
    void shouldDropIncompleteItems() {
        IssueParser.ParseResult result = parser.parse("""
                {"issues":[
                  {"file_path":"A.java","start_line":10,"category":"BUG","severity":"HIGH",
                   "title":"完整","description":"描述"},
                  {"file_path":"B.java","start_line":5,"category":"BUG"}
                ]}
                """);

        assertThat(result.success()).isTrue();
        assertThat(result.items()).hasSize(2);

        JsonNode complete = result.items().get(0);
        RawIssue raw = parser.toRawIssue(complete, "BugAgent", "BUG");
        assertThat(raw).isNotNull();
        assertThat(raw.title()).isEqualTo("完整");

        JsonNode incomplete = result.items().get(1);
        assertThat(parser.toRawIssue(incomplete, "BugAgent", "BUG")).isNull();
    }

    @Test
    @DisplayName("实测 E-03：severity 归一化")
    void shouldNormalizeSeverityInRawIssue() {
        IssueParser.ParseResult result = parser.parse("""
                {"issues":[{"file_path":"A.java","start_line":1,"category":"bug",
                "severity":"warning","title":"t","description":"d"}]}
                """);

        RawIssue raw = parser.toRawIssue(result.items().get(0), "BugAgent", "BUG");

        assertThat(raw.severity()).isEqualTo("MEDIUM");
        assertThat(raw.category()).isEqualTo("BUG");
    }

    @Test
    @DisplayName("无法识别的 category 使用 Agent 类别兜底")
    void shouldFallbackCategoryToAgent() {
        IssueParser.ParseResult result = parser.parse("""
                {"issues":[{"file_path":"A.java","start_line":1,"category":"unknown-thing",
                "severity":"HIGH","title":"t","description":"d"}]}
                """);

        RawIssue raw = parser.toRawIssue(result.items().get(0), "SecurityAgent", "SECURITY");

        assertThat(raw.category()).isEqualTo("SECURITY");
    }

    @Test
    @DisplayName("end_line 缺失时等于 start_line")
    void shouldDefaultEndLine() {
        IssueParser.ParseResult result = parser.parse("""
                {"issues":[{"file_path":"A.java","start_line":7,"category":"BUG",
                "severity":"HIGH","title":"t","description":"d"}]}
                """);

        RawIssue raw = parser.toRawIssue(result.items().get(0), "BugAgent", "BUG");

        assertThat(raw.endLine()).isEqualTo(7);
    }

    @Test
    @DisplayName("confidence 缺失时取默认值 0.70")
    void shouldDefaultConfidence() {
        IssueParser.ParseResult result = parser.parse("""
                {"issues":[{"file_path":"A.java","start_line":1,"category":"BUG",
                "severity":"HIGH","title":"t","description":"d"}]}
                """);

        RawIssue raw = parser.toRawIssue(result.items().get(0), "BugAgent", "BUG");

        assertThat(raw.confidence()).isEqualTo(0.70);
    }

    @Test
    @DisplayName("confidence 超出范围时被裁剪")
    void shouldClampConfidence() {
        IssueParser.ParseResult result = parser.parse("""
                {"issues":[{"file_path":"A.java","start_line":1,"category":"BUG",
                "severity":"HIGH","title":"t","description":"d","confidence":5.0}]}
                """);

        RawIssue raw = parser.toRawIssue(result.items().get(0), "BugAgent", "BUG");

        assertThat(raw.confidence()).isEqualTo(1.0);
    }

    @Test
    @DisplayName("标题超长时被截断到 200 字符")
    void shouldTruncateTitle() {
        String longTitle = "x".repeat(300);
        IssueParser.ParseResult result = parser.parse(
                "{\"issues\":[{\"file_path\":\"A.java\",\"start_line\":1,\"category\":\"BUG\","
                        + "\"severity\":\"HIGH\",\"title\":\"" + longTitle + "\",\"description\":\"d\"}]}");

        RawIssue raw = parser.toRawIssue(result.items().get(0), "BugAgent", "BUG");

        assertThat(raw.title()).hasSize(200);
    }

    @Test
    @DisplayName("被 issue 包裹的条目可解包")
    void shouldUnwrapNestedIssue() {
        IssueParser.ParseResult result = parser.parse("""
                {"issues":[{"issue":{"file_path":"A.java","start_line":1,"category":"BUG",
                "severity":"HIGH","title":"t","description":"d"}}]}
                """);

        RawIssue raw = parser.toRawIssue(result.items().get(0), "BugAgent", "BUG");

        assertThat(raw).isNotNull();
        assertThat(raw.title()).isEqualTo("t");
    }

    @Test
    @DisplayName("行号为 0 或负数时该条被丢弃")
    void shouldDropInvalidLine() {
        IssueParser.ParseResult result = parser.parse("""
                {"issues":[{"file_path":"A.java","start_line":0,"category":"BUG",
                "severity":"HIGH","title":"t","description":"d"}]}
                """);

        assertThat(parser.toRawIssue(result.items().get(0), "BugAgent", "BUG")).isNull();
    }

    @Test
    @DisplayName("围栏剥离方法正确")
    void shouldStripFenceCorrectly() {
        assertThat(IssueParser.stripCodeFence("```json\n{}\n```")).isEqualTo("{}");
        assertThat(IssueParser.stripCodeFence("```\n{}\n```")).isEqualTo("{}");
        assertThat(IssueParser.stripCodeFence("{}")).isEqualTo("{}");
    }
}
