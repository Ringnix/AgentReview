package com.agentreview.fusion;

import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * 冲突标记。
 *
 * <p>同一位置、同一类别，但严重程度相差两级以上且未被判为重复时，
 * 标记为存在分歧，**不合并**，保留双方供人工判断。
 */
@Component
public class ConflictDetector {

    /** 严重程度相差达到此级别即视为分歧。 */
    static final int SEVERITY_GAP = 2;

    public List<FusedIssue> mark(List<FusedIssue> issues, IssueDeduplicator deduplicator) {
        List<FusedIssue> result = new ArrayList<>(issues.size());
        for (int i = 0; i < issues.size(); i++) {
            FusedIssue current = issues.get(i);
            boolean conflict = false;
            for (int j = 0; j < issues.size(); j++) {
                if (i == j) {
                    continue;
                }
                if (isConflict(current, issues.get(j), deduplicator)) {
                    conflict = true;
                    break;
                }
            }
            result.add(current.withConflict(conflict));
        }
        return result;
    }

    static boolean isConflict(FusedIssue a, FusedIssue b, IssueDeduplicator deduplicator) {
        if (a.filePath() == null || !a.filePath().equals(b.filePath())) {
            return false;
        }
        if (a.startLine() == null || b.startLine() == null) {
            return false;
        }
        if (Math.abs(a.startLine() - b.startLine()) > IssueDeduplicator.LINE_TOLERANCE) {
            return false;
        }
        if (a.category() == null || !a.category().equals(b.category())) {
            return false;
        }
        if (IssueDeduplicator.isDuplicate(a, b)) {
            return false;
        }
        int gap = Math.abs(IssueNormalizer.severityRank(a.severity())
                - IssueNormalizer.severityRank(b.severity()));
        return gap >= SEVERITY_GAP;
    }
}
