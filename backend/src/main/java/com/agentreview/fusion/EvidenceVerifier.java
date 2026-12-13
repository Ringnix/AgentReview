package com.agentreview.fusion;

import com.agentreview.detector.CodeContext;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * 证据核验。四层校验，逐层降级。
 *
 * <p>核验不通过的问题**保留但标记**，不删除——避免编造的问题被放过，
 * 也避免真实问题被误删（NFR-17）。
 */
@Component
public class EvidenceVerifier {

    public static final String VERIFIED = "VERIFIED";
    public static final String UNVERIFIED = "UNVERIFIED";
    public static final String OUT_OF_RANGE = "OUT_OF_RANGE";
    public static final String NO_EVIDENCE = "NO_EVIDENCE";

    /** 证据缺失时的置信度折减系数。 */
    private static final double NO_EVIDENCE_FACTOR = 0.6;
    private static final double UNVERIFIED_FACTOR = 0.8;

    /**
     * 核验并返回标记后的问题。
     *
     * @param issue     待核验问题
     * @param contexts  本次提交的文件上下文，按相对路径索引
     */
    public FusedIssue verify(FusedIssue issue, Map<String, CodeContext> contexts) {
        CodeContext ctx = contexts.get(issue.filePath());
        if (ctx == null) {
            return issue.withVerifyFlag(UNVERIFIED)
                    .withConfidence(scale(issue.confidence(), UNVERIFIED_FACTOR));
        }

        Integer start = issue.startLine();
        if (start == null || start < 1 || start > ctx.lineCount()) {
            return issue.withVerifyFlag(OUT_OF_RANGE)
                    .withLine(null, null)
                    .withConfidence(scale(issue.confidence(), UNVERIFIED_FACTOR));
        }

        String evidence = issue.evidence();
        if (evidence == null || evidence.isBlank()) {
            return issue.withVerifyFlag(NO_EVIDENCE)
                    .withConfidence(scale(issue.confidence(), NO_EVIDENCE_FACTOR));
        }

        if (containsIgnoringWhitespace(ctx.content(), evidence)) {
            return issue.withVerifyFlag(VERIFIED);
        }
        return issue.withVerifyFlag(NO_EVIDENCE)
                .withConfidence(scale(issue.confidence(), NO_EVIDENCE_FACTOR));
    }

    /** 去空白后做子串匹配，容忍缩进与换行差异。 */
    static boolean containsIgnoringWhitespace(String source, String target) {
        if (source == null || target == null) {
            return false;
        }
        String normalizedSource = stripWhitespace(source);
        String normalizedTarget = stripWhitespace(target);
        return !normalizedTarget.isEmpty() && normalizedSource.contains(normalizedTarget);
    }

    private static String stripWhitespace(String value) {
        StringBuilder sb = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (!Character.isWhitespace(c)) {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static double scale(Double confidence, double factor) {
        double base = confidence == null ? 0.7 : confidence;
        double scaled = base * factor;
        return Math.max(0.0, Math.min(1.0, Math.round(scaled * 100.0) / 100.0));
    }
}
