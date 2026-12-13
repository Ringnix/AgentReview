package com.agentreview.detector;

import com.puppycrawl.tools.checkstyle.Checker;
import com.puppycrawl.tools.checkstyle.ConfigurationLoader;
import com.puppycrawl.tools.checkstyle.PropertiesExpander;
import com.puppycrawl.tools.checkstyle.api.AuditEvent;
import com.puppycrawl.tools.checkstyle.api.AuditListener;
import com.puppycrawl.tools.checkstyle.api.CheckstyleException;
import com.puppycrawl.tools.checkstyle.api.Configuration;
import com.puppycrawl.tools.checkstyle.api.SeverityLevel;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.xml.sax.InputSource;

/**
 * 基于 Checkstyle 的风格检测器。
 *
 * <p>使用成熟引擎 Checkstyle 的 {@code Checker} API，不自行实现风格规则。
 * Checkstyle 需要磁盘文件，代码片段会先物化到临时目录再分析。
 */
public class CheckstyleDetector implements Detector {

    private static final Logger log = LoggerFactory.getLogger(CheckstyleDetector.class);

    private final String agentName;
    private final String category;
    private final String configResource;
    private final int maxIssues;
    private final Path tempRoot;

    public CheckstyleDetector(String agentName, String category, String configResource,
                              int maxIssues, Path tempRoot) {
        this.agentName = agentName;
        this.category = category;
        this.configResource = configResource;
        this.maxIssues = maxIssues;
        this.tempRoot = tempRoot;
    }

    @Override
    public DetectorType type() {
        return DetectorType.CHECKSTYLE;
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

        Path workDir = null;
        List<RawIssue> issues = new ArrayList<>();
        Map<File, CodeContext> fileToContext = new HashMap<>();

        try {
            workDir = Files.createTempDirectory(tempRoot, "checkstyle-");
            List<File> files = new ArrayList<>();
            for (CodeContext ctx : contexts) {
                Path target = workDir.resolve(ctx.filePath().replace('/', '_')).normalize();
                if (!target.startsWith(workDir)) {
                    continue;
                }
                Files.writeString(target, ctx.content(), StandardCharsets.UTF_8);
                File f = target.toFile();
                files.add(f);
                fileToContext.put(f, ctx);
            }

            if (files.isEmpty()) {
                return List.of();
            }

            Configuration configuration = loadConfiguration();

            Collector collector = new Collector(byPath, byName);
            Checker checker = new Checker();
            checker.setModuleClassLoader(Thread.currentThread().getContextClassLoader());
            checker.configure(configuration);
            checker.addListener(collector);
            checker.process(files);
            checker.destroy();

            for (Collected c : collector.collected) {
                if (issues.size() >= maxIssues) {
                    log.warn("Checkstyle 问题数达到上限 {} agent={}，其余问题被截断", maxIssues, agentName);
                    break;
                }
                CodeContext ctx = c.context != null ? c.context : fileToContext.get(c.file);
                if (ctx == null) {
                    continue;
                }
                issues.add(RawIssue.fromRule(
                        agentName,
                        DetectorType.CHECKSTYLE.name(),
                        ctx.filePath(),
                        c.line,
                        c.line,
                        category,
                        mapSeverity(c.severity),
                        shortCheckName(c.sourceName) + "：" + c.message,
                        c.message,
                        ctx.line(c.line),
                        null,
                        c.sourceName));
            }
        } catch (CheckstyleException | IOException e) {
            log.error("Checkstyle 分析异常 agent={}", agentName, e);
            throw new IllegalStateException("Checkstyle 分析失败：" + e.getMessage(), e);
        } finally {
            cleanup(workDir);
        }

        return issues;
    }

    private Configuration loadConfiguration() throws IOException, CheckstyleException {
        PropertiesExpander properties = new PropertiesExpander(new Properties());
        ClassPathResource resource = new ClassPathResource(configResource, CheckstyleDetector.class.getClassLoader());
        if (!resource.exists()) {
            return ConfigurationLoader.loadConfiguration(configResource, properties);
        }
        // Read the stream directly so a Spring Boot nested resource URL also works.
        try (InputStream stream = resource.getInputStream()) {
            return ConfigurationLoader.loadConfiguration(new InputSource(stream), properties,
                    ConfigurationLoader.IgnoredModulesOptions.EXECUTE);
        }
    }

    /**
     * 把 Checkstyle 的全限定检查类名转成可读名称。
     *
     * <p>例：{@code com.puppycrawl.tools.checkstyle.checks.coding.PackageDeclarationCheck}
     * → {@code PackageDeclaration}。{@code ruleId} 仍保留全限定名以便追溯。
     */
    static String shortCheckName(String sourceName) {
        if (sourceName == null || sourceName.isBlank()) {
            return "Checkstyle";
        }
        int index = sourceName.lastIndexOf('.');
        String simple = index >= 0 ? sourceName.substring(index + 1) : sourceName;
        return simple.endsWith("Check") && simple.length() > "Check".length()
                ? simple.substring(0, simple.length() - "Check".length())
                : simple;
    }

    static String mapSeverity(SeverityLevel level) {
        if (level == null) {
            return "INFO";
        }
        return switch (level) {
            case ERROR -> "HIGH";
            case WARNING -> "MEDIUM";
            case INFO -> "INFO";
            case IGNORE -> "INFO";
        };
    }

    private void cleanup(Path dir) {
        if (dir == null || !Files.exists(dir)) {
            return;
        }
        try (var walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                    // 清理失败不影响主流程
                }
            });
        } catch (IOException e) {
            log.warn("清理临时目录失败 dir={}", dir);
        }
    }

    private record Collected(File file, int line, String message, String sourceName,
                             SeverityLevel severity, CodeContext context) {
    }

    /** 收集 Checkstyle 违规。线程安全。 */
    private static final class Collector implements AuditListener {

        private final Map<String, CodeContext> byPath;
        private final Map<String, CodeContext> byName;
        private final List<Collected> collected = java.util.Collections.synchronizedList(new ArrayList<>());
        private final Map<String, CodeContext> currentFile = new ConcurrentHashMap<>();

        private Collector(Map<String, CodeContext> byPath, Map<String, CodeContext> byName) {
            this.byPath = byPath;
            this.byName = byName;
        }

        @Override
        public void auditStarted(AuditEvent event) {
            // 无需处理
        }

        @Override
        public void auditFinished(AuditEvent event) {
            // 无需处理
        }

        @Override
        public void fileStarted(AuditEvent event) {
            // 无需处理
        }

        @Override
        public void fileFinished(AuditEvent event) {
            currentFile.remove(event.getFileName());
        }

        @Override
        public void addError(AuditEvent event) {
            File file = new File(event.getFileName());
            String name = file.getName();
            CodeContext ctx = byPath.get(name);
            if (ctx == null) {
                ctx = byName.get(name);
            }
            collected.add(new Collected(file, event.getLine(), event.getMessage(),
                    event.getSourceName(), event.getSeverityLevel(), ctx));
        }

        @Override
        public void addException(AuditEvent event, Throwable throwable) {
            log.warn("Checkstyle 处理文件异常 file={} msg={}",
                    event.getFileName(), throwable.getMessage());
        }
    }
}
