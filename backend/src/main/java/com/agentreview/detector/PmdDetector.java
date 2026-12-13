package com.agentreview.detector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.sourceforge.pmd.PMDConfiguration;
import net.sourceforge.pmd.PmdAnalysis;
import net.sourceforge.pmd.lang.document.FileId;
import net.sourceforge.pmd.lang.rule.RulePriority;
import net.sourceforge.pmd.lang.rule.RuleSet;
import net.sourceforge.pmd.reporting.Report;
import net.sourceforge.pmd.reporting.RuleViolation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 基于 PMD 的规则检测器。
 *
 * <p>使用成熟引擎 PMD 7 的 {@code PmdAnalysis} API，不自行实现规则。
 * 每个 Agent 对应一个 PMD 规则集，独立执行，便于按维度归因与统计。
 */
public class PmdDetector implements Detector {

    private static final Logger log = LoggerFactory.getLogger(PmdDetector.class);

    private final String agentName;
    private final String category;
    private final List<String> ruleSetResources;
    private final int maxIssues;

    public PmdDetector(String agentName, String category, List<String> ruleSetResources, int maxIssues) {
        this.agentName = agentName;
        this.category = category;
        this.ruleSetResources = List.copyOf(ruleSetResources);
        this.maxIssues = maxIssues;
    }

    @Override
    public DetectorType type() {
        return DetectorType.PMD;
    }

    @Override
    public String agentName() {
        return agentName;
    }

    @Override
    public List<RawIssue> detect(List<CodeContext> contexts) {
        if (contexts == null || contexts.isEmpty()) {
            return List.of();
        }

        Map<String, CodeContext> byPath = new HashMap<>();
        Map<String, CodeContext> byName = new HashMap<>();
        for (CodeContext ctx : contexts) {
            byPath.put(ctx.filePath(), ctx);
            byName.putIfAbsent(ctx.fileName(), ctx);
        }

        PMDConfiguration config = new PMDConfiguration();
        config.setIgnoreIncrementalAnalysis(true);
        config.setThreads(1);
        config.setMinimumPriority(RulePriority.LOW);

        List<RawIssue> issues = new ArrayList<>();

        try (PmdAnalysis analysis = PmdAnalysis.create(config)) {
            List<RuleSet> ruleSets = analysis.newRuleSetLoader().loadFromResources(ruleSetResources);
            if (ruleSets.isEmpty()) {
                log.warn("PMD 规则集为空 agent={} resources={}", agentName, ruleSetResources);
                return List.of();
            }
            analysis.addRuleSets(ruleSets);

            for (CodeContext ctx : contexts) {
                analysis.files().addSourceFile(FileId.fromPathLikeString(ctx.filePath()), ctx.content());
            }

            Report report = analysis.performAnalysisAndCollectReport();

            for (Report.ProcessingError error : report.getProcessingErrors()) {
                log.warn("PMD 处理文件失败 agent={} file={} msg={}",
                        agentName, error.getFileId(), error.getMsg());
            }

            for (RuleViolation violation : report.getViolations()) {
                if (issues.size() >= maxIssues) {
                    log.warn("PMD 问题数达到上限 {} agent={}，其余问题被截断", maxIssues, agentName);
                    break;
                }
                CodeContext ctx = resolveContext(violation, byPath, byName);
                if (ctx == null) {
                    continue;
                }
                issues.add(toRawIssue(violation, ctx));
            }
        } catch (RuntimeException e) {
            log.error("PMD 分析异常 agent={}", agentName, e);
            throw e;
        }

        return issues;
    }

    private CodeContext resolveContext(RuleViolation violation,
                                       Map<String, CodeContext> byPath,
                                       Map<String, CodeContext> byName) {
        FileId fileId = violation.getFileId();
        if (fileId == null) {
            return null;
        }
        CodeContext ctx = byPath.get(fileId.getOriginalPath());
        if (ctx != null) {
            return ctx;
        }
        ctx = byPath.get(fileId.getFileName());
        if (ctx != null) {
            return ctx;
        }
        return byName.get(fileId.getFileName());
    }

    private RawIssue toRawIssue(RuleViolation violation, CodeContext ctx) {
        int startLine = violation.getBeginLine();
        int endLine = Math.max(startLine, violation.getEndLine());
        String ruleName = violation.getRule().getName();
        String evidence = ctx.lines(startLine, endLine);

        return RawIssue.fromRule(
                agentName,
                DetectorType.PMD.name(),
                ctx.filePath(),
                startLine,
                endLine,
                category,
                mapPriority(violation.getRule().getPriority()),
                ruleName,
                violation.getDescription(),
                evidence,
                violation.getRule().getExternalInfoUrl(),
                ruleName);
    }

    /** PMD priority（1—5）到五级严重程度的映射。 */
    static String mapPriority(RulePriority priority) {
        if (priority == null) {
            return "INFO";
        }
        return switch (priority.getPriority()) {
            case 1 -> "CRITICAL";
            case 2 -> "HIGH";
            case 3 -> "MEDIUM";
            case 4 -> "LOW";
            default -> "INFO";
        };
    }
}
