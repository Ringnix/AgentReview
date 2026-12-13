package com.agentreview.fusion;

import com.agentreview.detector.CodeContext;
import com.agentreview.detector.RawIssue;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * 融合服务。两种模式共用的下游链路。
 *
 * <p>流程：标准化 → 证据核验 → 去重合并 → 冲突标记。
 * 全部为确定性逻辑，不调用 LLM，保证结果可复现、可解释。
 */
@Service
public class FusionService {

    /** 融合结果。 */
    public record FusionResult(List<FusedIssue> issues,
                               int droppedCount,
                               int mergedCount,
                               int conflictCount) {
    }

    private final EvidenceVerifier evidenceVerifier;
    private final IssueDeduplicator deduplicator;
    private final ConflictDetector conflictDetector;

    public FusionService(EvidenceVerifier evidenceVerifier,
                         IssueDeduplicator deduplicator,
                         ConflictDetector conflictDetector) {
        this.evidenceVerifier = evidenceVerifier;
        this.deduplicator = deduplicator;
        this.conflictDetector = conflictDetector;
    }

    /**
     * 融合原始问题。
     *
     * @param rawIssues 各检测器产出的原始问题
     * @param contexts  本次提交的文件上下文，按相对路径索引
     */
    public FusionResult fuse(List<RawIssue> rawIssues, Map<String, CodeContext> contexts) {
        if (rawIssues == null || rawIssues.isEmpty()) {
            return new FusionResult(List.of(), 0, 0, 0);
        }

        Map<String, CodeContext> ctxMap = contexts == null ? Map.of() : contexts;

        List<FusedIssue> normalized = new ArrayList<>();
        for (RawIssue raw : rawIssues) {
            if (raw == null || raw.filePath() == null || raw.title() == null) {
                continue;
            }
            normalized.add(toFused(raw));
        }

        List<FusedIssue> verified = new ArrayList<>(normalized.size());
        for (FusedIssue issue : normalized) {
            verified.add(evidenceVerifier.verify(issue, ctxMap));
        }

        int beforeDedup = verified.size();
        List<FusedIssue> deduped = deduplicator.dedup(verified);
        int mergedCount = beforeDedup - deduped.size();

        List<FusedIssue> marked = conflictDetector.mark(deduped, deduplicator);
        int conflictCount = (int) marked.stream().filter(FusedIssue::conflictFlag).count();

        return new FusionResult(marked, 0, mergedCount, conflictCount);
    }

    private FusedIssue toFused(RawIssue raw) {
        List<FusedIssue.SourceRef> sources = List.of(
                new FusedIssue.SourceRef(raw.agentName(), raw.rawJson()));
        return new FusedIssue(
                raw.filePath(),
                raw.startLine(),
                raw.endLine(),
                raw.category(),
                raw.severity(),
                raw.title(),
                raw.description(),
                raw.evidence(),
                raw.suggestion(),
                raw.confidence(),
                EvidenceVerifier.UNVERIFIED,
                false,
                raw.ruleId(),
                sources);
    }

    /** 按相对路径建立上下文索引。 */
    public static Map<String, CodeContext> indexContexts(List<CodeContext> contexts) {
        Map<String, CodeContext> map = new LinkedHashMap<>();
        for (CodeContext ctx : contexts) {
            map.put(ctx.filePath(), ctx);
        }
        return map;
    }
}
