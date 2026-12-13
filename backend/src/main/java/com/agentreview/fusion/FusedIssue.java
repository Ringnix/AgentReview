package com.agentreview.fusion;

import java.util.List;

/**
 * 融合后的问题。可直接落库。
 *
 * @param verifyFlag   VERIFIED / UNVERIFIED / OUT_OF_RANGE / NO_EVIDENCE
 * @param conflictFlag 是否存在 Agent 分歧
 * @param sources      来源 Agent 与各自原始 JSON，保留多来源追溯
 */
public record FusedIssue(String filePath,
                         Integer startLine,
                         Integer endLine,
                         String category,
                         String severity,
                         String title,
                         String description,
                         String evidence,
                         String suggestion,
                         Double confidence,
                         String verifyFlag,
                         boolean conflictFlag,
                         String ruleId,
                         List<SourceRef> sources) {

    /** 问题来源。 */
    public record SourceRef(String agentName, String rawJson) {
    }

    public FusedIssue withSources(List<SourceRef> newSources) {
        return new FusedIssue(filePath, startLine, endLine, category, severity, title, description,
                evidence, suggestion, confidence, verifyFlag, conflictFlag, ruleId, newSources);
    }

    public FusedIssue withConflict(boolean conflict) {
        return new FusedIssue(filePath, startLine, endLine, category, severity, title, description,
                evidence, suggestion, confidence, verifyFlag, conflict, ruleId, sources);
    }

    public FusedIssue withConfidence(double newConfidence) {
        return new FusedIssue(filePath, startLine, endLine, category, severity, title, description,
                evidence, suggestion, newConfidence, verifyFlag, conflictFlag, ruleId, sources);
    }

    public FusedIssue withVerifyFlag(String flag) {
        return new FusedIssue(filePath, startLine, endLine, category, severity, title, description,
                evidence, suggestion, confidence, flag, conflictFlag, ruleId, sources);
    }

    public FusedIssue withLine(Integer start, Integer end) {
        return new FusedIssue(filePath, start, end, category, severity, title, description,
                evidence, suggestion, confidence, verifyFlag, conflictFlag, ruleId, sources);
    }
}
