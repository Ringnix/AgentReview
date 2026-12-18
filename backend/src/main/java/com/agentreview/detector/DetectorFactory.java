package com.agentreview.detector;

import com.agentreview.config.StorageProperties;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 检测器工厂。按 Agent 与模式构造检测器。
 *
 * <p>规则模式的规则集映射（详细设计 §5.2）：
 * <ul>
 *   <li>BugAgent → PMD errorprone</li>
 *   <li>SecurityAgent → PMD security</li>
 *   <li>PerformanceAgent → PMD performance</li>
 *   <li>QualityAgent → PMD bestpractices + Checkstyle（去除 XPath 模块的 google 规则集）</li>
 * </ul>
 */
@Component
public class DetectorFactory {

    private static final Logger log = LoggerFactory.getLogger(DetectorFactory.class);

    public static final String PROJECT_AGENT = "ProjectAnalysisAgent";

    /** 单个 Agent 的问题数上限，防止规则全开时淹没报告。 */
    public static final int MAX_ISSUES_PER_AGENT = 500;

    private static final Map<String, String> AGENT_CATEGORY = Map.of(
            "BugAgent", "BUG",
            "SecurityAgent", "SECURITY",
            "PerformanceAgent", "PERFORMANCE",
            "QualityAgent", "QUALITY");

    private static final Map<String, List<String>> PMD_RULESETS = Map.of(
            "BugAgent", List.of("category/java/errorprone.xml"),
            "SecurityAgent", List.of("category/java/security.xml"),
            "PerformanceAgent", List.of("category/java/performance.xml"),
            "QualityAgent", List.of("category/java/bestpractices.xml"));

    /**
     * Checkstyle 配置：官方 google_checks.xml 去除 XPath 模块后的版本。
     *
     * <p>原因：google_checks.xml 的 MatchXpath / SuppressionXpathFilter 依赖 Saxon 13.x，
     * 而 PMD 7.30.0 的 XPath 规则依赖 Saxon <= 12.x，两者无法共存。
     * 本配置保留全部 99 个 Checkstyle 检查模块，仅移除 XPath 相关过滤器。
     */
    private static final String CHECKSTYLE_CONFIG = "checkstyle/quality_checks.xml";

    private final StorageProperties storageProperties;

    public DetectorFactory(StorageProperties storageProperties) {
        this.storageProperties = storageProperties;
    }

    /** Agent 固定类别。 */
    public static String categoryOf(String agentName) {
        return AGENT_CATEGORY.getOrDefault(agentName, "QUALITY");
    }

    /** 当前注册的受控静态分析适配器。 */
    public Map<String, java.util.function.Function<String, Detector>> ruleAdapters() {
        return Map.of("java", this::ruleDetector);
    }

    /** 构造规则模式下的检测器。 */
    public Detector ruleDetector(String agentName) {
        String category = categoryOf(agentName);
        List<String> ruleSets = PMD_RULESETS.get(agentName);

        if (ruleSets == null) {
            return new CheckstyleDetector(agentName, category, CHECKSTYLE_CONFIG,
                    MAX_ISSUES_PER_AGENT, tempRoot());
        }

        PmdDetector pmd = new PmdDetector(agentName, category, ruleSets, MAX_ISSUES_PER_AGENT);
        if (!"QualityAgent".equals(agentName)) {
            return pmd;
        }

        // QualityAgent 同时使用 PMD 最佳实践与 Checkstyle 风格检查
        CheckstyleDetector checkstyle = new CheckstyleDetector(agentName, category,
                CHECKSTYLE_CONFIG, MAX_ISSUES_PER_AGENT, tempRoot());
        return new CompositeDetector(agentName, List.of(pmd, checkstyle));
    }

    /** Agent 与检测器类型的对应关系，用于 agent_execution.detector_type。 */
    public static DetectorType detectorTypeOf(String reviewMode, String agentName) {
        if ("AI".equalsIgnoreCase(reviewMode)) {
            return DetectorType.LLM;
        }
        return "QualityAgent".equals(agentName) ? DetectorType.CHECKSTYLE : DetectorType.PMD;
    }

    private Path tempRoot() {
        Path root = storageProperties.rootPath().resolve("tmp");
        try {
            Files.createDirectories(root);
        } catch (IOException e) {
            log.warn("创建临时目录失败 root={}", root);
        }
        return root;
    }
}
