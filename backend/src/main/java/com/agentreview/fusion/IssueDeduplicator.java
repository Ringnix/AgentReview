package com.agentreview.fusion;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * 去重与合并。
 *
 * <p>采用可解释的规则方法，不调用 LLM（M5 §6.5 要求先规则后语义）。
 */
@Component
public class IssueDeduplicator {

    /** 行号容差：两条问题起始行相差在此范围内视为同一位置。 */
    static final int LINE_TOLERANCE = 2;

    /** 标题相似度阈值：字符级 Jaccard。 */
    static final double TITLE_SIMILARITY_THRESHOLD = 0.8;

    /**
     * 去重并合并。
     *
     * @return 合并后的问题列表；被合并掉的问题会并入主记录的 sources
     */
    public List<FusedIssue> dedup(List<FusedIssue> issues) {
        List<FusedIssue> result = new ArrayList<>();
        for (FusedIssue candidate : issues) {
            FusedIssue mergedInto = null;
            for (FusedIssue existing : result) {
                if (isDuplicate(existing, candidate)) {
                    mergedInto = existing;
                    break;
                }
            }
            if (mergedInto == null) {
                result.add(candidate);
            } else {
                int index = result.indexOf(mergedInto);
                result.set(index, merge(mergedInto, candidate));
            }
        }
        return result;
    }

    static boolean isDuplicate(FusedIssue a, FusedIssue b) {
        if (!equalsIgnoreNull(a.filePath(), b.filePath())) {
            return false;
        }
        if (a.startLine() == null || b.startLine() == null) {
            return false;
        }
        if (Math.abs(a.startLine() - b.startLine()) > LINE_TOLERANCE) {
            return false;
        }
        if (!equalsIgnoreNull(a.category(), b.category())) {
            return false;
        }
        return titleSimilarity(a.title(), b.title()) >= TITLE_SIMILARITY_THRESHOLD;
    }

    /** 字符级 Jaccard 相似度。 */
    static double titleSimilarity(String t1, String t2) {
        Set<Character> s1 = charSet(t1);
        Set<Character> s2 = charSet(t2);
        if (s1.isEmpty() || s2.isEmpty()) {
            return 0.0;
        }
        int intersection = 0;
        for (Character c : s1) {
            if (s2.contains(c)) {
                intersection++;
            }
        }
        int union = s1.size() + s2.size() - intersection;
        return union == 0 ? 0.0 : (double) intersection / union;
    }

    private static Set<Character> charSet(String value) {
        Set<Character> set = new HashSet<>();
        if (value == null) {
            return set;
        }
        for (char c : value.toLowerCase().toCharArray()) {
            if (!Character.isWhitespace(c)) {
                set.add(c);
            }
        }
        return set;
    }

    /** 合并：保留更严重的一条；严重程度相同时保留更可信的一条；来源全部保留。 */
    static FusedIssue merge(FusedIssue primary, FusedIssue other) {
        int rankPrimary = IssueNormalizer.severityRank(primary.severity());
        int rankOther = IssueNormalizer.severityRank(other.severity());

        FusedIssue base;
        if (rankOther > rankPrimary) {
            base = other;
        } else if (rankPrimary > rankOther) {
            base = primary;
        } else {
            base = safeConfidence(other) > safeConfidence(primary) ? other : primary;
        }
        FusedIssue secondary = base == primary ? other : primary;

        List<FusedIssue.SourceRef> sources = new ArrayList<>(base.sources());
        for (FusedIssue.SourceRef ref : secondary.sources()) {
            boolean exists = sources.stream()
                    .anyMatch(s -> equalsIgnoreNull(s.agentName(), ref.agentName())
                            && equalsIgnoreNull(s.rawJson(), ref.rawJson()));
            if (!exists) {
                sources.add(ref);
            }
        }

        double maxConfidence = Math.max(safeConfidence(primary), safeConfidence(other));
        return base.withSources(sources).withConfidence(maxConfidence);
    }

    private static double safeConfidence(FusedIssue issue) {
        return issue.confidence() == null ? 0.0 : issue.confidence();
    }

    private static boolean equalsIgnoreNull(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }
}
