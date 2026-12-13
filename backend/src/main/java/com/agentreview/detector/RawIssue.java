package com.agentreview.detector;

/**
 * 检测器产出的原始问题。融合链路的输入。
 *
 * <p>规则模式的字段已由引擎直接给出；AI 模式的字段来自模型输出，可能不合法，
 * 需经解析、校验、归一化与证据核验。
 */
public record RawIssue(String agentName,
                       String detectorType,
                       String filePath,
                       Integer startLine,
                       Integer endLine,
                       String category,
                       String severity,
                       String title,
                       String description,
                       String evidence,
                       String suggestion,
                       Double confidence,
                       String ruleId,
                       String rawJson) {

    /** 规则模式产出：字段已规范化。 */
    public static RawIssue fromRule(String agentName, String detectorType, String filePath,
                                    int startLine, int endLine, String category, String severity,
                                    String title, String description, String evidence,
                                    String suggestion, String ruleId) {
        return new RawIssue(agentName, detectorType, filePath, startLine, endLine, category,
                severity, title, description, evidence, suggestion, 1.00, ruleId, null);
    }
}
