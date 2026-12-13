package com.agentreview.fusion;

import com.agentreview.detector.RawIssue;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.DeserializationFeature;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * AI 模式原始输出解析。
 *
 * <p>应对实测发现：
 * <ul>
 *   <li>E-01：输出可能被 ```json 围栏包裹</li>
 *   <li>E-02：返回可能是裸数组而非 {"issues":[...]}</li>
 *   <li>E-04：可能返回空内容</li>
 * </ul>
 */
@Component
public class IssueParser {

    private static final Logger log = LoggerFactory.getLogger(IssueParser.class);

    private static final Pattern FENCE = Pattern.compile(
            "^\\s*```(?:json|JSON)?\\s*\\n(.*?)\\n\\s*```\\s*$", Pattern.DOTALL);

    private static final List<String> LIST_KEYS = List.of("issues", "results", "findings", "problems");

    private final ObjectMapper objectMapper;

    public IssueParser(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /** 解析结果。 */
    public record ParseResult(boolean success, String errorCode, List<JsonNode> items) {

        public static ParseResult ok(List<JsonNode> items) {
            return new ParseResult(true, null, items);
        }

        public static ParseResult fail(String errorCode) {
            return new ParseResult(false, errorCode, List.of());
        }
    }

    public ParseResult parse(String rawContent) {
        if (rawContent == null || rawContent.isBlank()) {
            return ParseResult.fail("PARSE_EMPTY");
        }

        String text = stripCodeFence(rawContent);

        JsonNode root;
        try {
            root = objectMapper.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readTree(text);
        } catch (Exception e) {
            log.debug("JSON 解析失败：{}", e.getMessage());
            return ParseResult.fail("PARSE_INVALID");
        }

        List<JsonNode> items = extractItems(root);
        if (items == null) {
            return ParseResult.fail("PARSE_INVALID");
        }
        return ParseResult.ok(items);
    }

    /** 剥离 Markdown 代码围栏。 */
    static String stripCodeFence(String text) {
        Matcher matcher = FENCE.matcher(text.trim());
        return matcher.matches() ? matcher.group(1) : text.trim();
    }

    /** 兼容裸数组与对象两种形态。 */
    static List<JsonNode> extractItems(JsonNode root) {
        List<JsonNode> items = new ArrayList<>();
        if (root == null || root.isNull()) {
            return null;
        }
        if (root.isArray()) {
            root.forEach(items::add);
            return items;
        }
        if (root.isObject()) {
            for (String key : LIST_KEYS) {
                JsonNode node = root.get(key);
                if (node != null && node.isArray()) {
                    node.forEach(items::add);
                    return items;
                }
            }
        }
        return null;
    }

    /**
     * 逐条字段校验并转换为 RawIssue。
     *
     * <p>单条校验失败只丢弃该条，不影响同批其他条目。
     */
    public RawIssue toRawIssue(JsonNode item, String agentName, String agentCategory) {
        if (item == null || !item.isObject()) {
            return null;
        }
        JsonNode node = item;
        if (node.has("issue") && node.get("issue").isObject()) {
            node = node.get("issue");
        }

        String filePath = text(node, "file_path");
        Integer startLine = intValue(node, "start_line");
        String title = text(node, "title");
        String description = text(node, "description");
        if (filePath == null || startLine == null || startLine < 1
                || title == null || description == null) {
            return null;
        }

        Integer endLine = intValue(node, "end_line");
        if (endLine == null || endLine < startLine) {
            endLine = startLine;
        }

        Double confidence = doubleValue(node, "confidence");

        return new RawIssue(
                agentName,
                "LLM",
                filePath,
                startLine,
                endLine,
                IssueNormalizer.category(text(node, "category"), agentCategory),
                IssueNormalizer.severity(text(node, "severity")),
                truncate(title, 200),
                description,
                text(node, "evidence"),
                text(node, "suggestion"),
                confidence == null ? 0.70 : confidence,
                null,
                node.toString());
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        String s = value.asText();
        return s.isBlank() ? null : s;
    }

    private Integer intValue(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        if (value.isInt() || value.isLong()) {
            return value.asInt();
        }
        try {
            return Integer.parseInt(value.asText().trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private Double doubleValue(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        if (value.isNumber()) {
            double d = value.asDouble();
            return d < 0.0 ? 0.0 : Math.min(1.0, d);
        }
        try {
            double d = Double.parseDouble(value.asText().trim());
            return d < 0.0 ? 0.0 : Math.min(1.0, d);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private String truncate(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }
}
