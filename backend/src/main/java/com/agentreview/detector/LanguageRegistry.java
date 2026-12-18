package com.agentreview.detector;

import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

public final class LanguageRegistry {
    public enum Kind { SOURCE, TEST, CONFIG, BUILD_MANIFEST, DOCUMENTATION, GENERATED, VENDOR, BINARY, UNKNOWN }

    public record Metadata(String language, Kind kind, double confidence, String ignoreReason) {
        public boolean reviewable() { return ignoreReason == null && (kind == Kind.SOURCE || kind == Kind.TEST); }
        public boolean contextOnly() { return ignoreReason == null && Set.of(Kind.CONFIG, Kind.BUILD_MANIFEST, Kind.DOCUMENTATION).contains(kind); }
    }

    private static final Map<String, String> EXTENSIONS = Map.ofEntries(
            Map.entry("java", "java"), Map.entry("kt", "kotlin"), Map.entry("kts", "kotlin"),
            Map.entry("py", "python"), Map.entry("pyi", "python"),
            Map.entry("js", "javascript"), Map.entry("mjs", "javascript"), Map.entry("cjs", "javascript"),
            Map.entry("ts", "typescript"), Map.entry("mts", "typescript"), Map.entry("cts", "typescript"),
            Map.entry("jsx", "jsx"), Map.entry("tsx", "tsx"), Map.entry("vue", "vue"),
            Map.entry("go", "go"), Map.entry("rs", "rust"), Map.entry("c", "c"), Map.entry("h", "c"),
            Map.entry("cpp", "cpp"), Map.entry("cc", "cpp"), Map.entry("cxx", "cpp"), Map.entry("hpp", "cpp"),
            Map.entry("cs", "csharp"), Map.entry("php", "php"), Map.entry("rb", "ruby"),
            Map.entry("swift", "swift"), Map.entry("sql", "sql"),
            Map.entry("sh", "bash"), Map.entry("bash", "bash"));
    private static final Set<String> MANIFESTS = Set.of("package.json", "pom.xml", "build.gradle",
            "build.gradle.kts", "settings.gradle", "settings.gradle.kts", "requirements.txt", "pyproject.toml",
            "go.mod", "cargo.toml", "composer.json", "gemfile", "makefile");
    private static final Set<String> CONFIG_SUFFIXES = Set.of("yaml", "yml", "toml", "json", "xml", "properties",
            "ini", "conf", "tf", "tfvars");
    private static final Set<String> VENDOR = Set.of(".git", "node_modules", "vendor", ".venv", "bower_components");
    private static final Set<String> GENERATED = Set.of("dist", "build", "target", "__pycache__", ".next", "coverage");
    private static final Pattern TEST_PATH = Pattern.compile(
            "(?:^|/)(?:tests?|__tests__|spec)/|(?:^|/)(?:test_[^/]+|[^/]+(?:[._]test|[._]spec|tests?))\\.[^.]+$");
    private static final Pattern SHEBANG = Pattern.compile(
            "(?:^|[\\s/])(?:python[\\d.]*|node|php|ruby|bash|dash|zsh|sh)(?=\\s|$)");

    private LanguageRegistry() {}

    public static Metadata classify(String path, String text, boolean gitIgnored) {
        String normalized = path.toLowerCase(Locale.ROOT);
        String name = normalized.substring(normalized.lastIndexOf('/') + 1);
        String ext = name.contains(".") ? name.substring(name.lastIndexOf('.') + 1) : "";
        String language = EXTENSIONS.getOrDefault(ext, "unknown");
        for (String segment : normalized.substring(0, normalized.length() - name.length()).split("/")) {
            if (VENDOR.contains(segment)) return new Metadata(language, Kind.VENDOR, 1, "VENDOR_DIRECTORY");
            if (GENERATED.contains(segment)) return new Metadata(language, Kind.GENERATED, 1, "BUILD_OUTPUT");
        }
        if (name.startsWith(".env") && !".env.example".equals(name)
                || Set.of("pem", "key", "p12", "jks", "pfx", "tfvars").contains(ext)
                || Set.of(".npmrc", ".pypirc", ".netrc", "id_rsa", "id_ed25519").contains(name)) {
            return new Metadata("unknown", Kind.CONFIG, 1, "SENSITIVE_FILE");
        }
        if (text == null || text.codePoints().anyMatch(c -> c < 32 && c != '\n' && c != '\r' && c != '\t' && c != '\f')) {
            return new Metadata("unknown", Kind.BINARY, 1, "NON_UTF8_OR_BINARY");
        }
        String reason = gitIgnored ? "GITIGNORE" : null;
        if (MANIFESTS.contains(name)) return new Metadata(language, Kind.BUILD_MANIFEST, 1, reason);
        if (CONFIG_SUFFIXES.contains(ext) || name.startsWith("dockerfile") || name.startsWith("eslint.config.")
                || ".env.example".equals(name)) return new Metadata(language, Kind.CONFIG, 1, reason);
        if (Set.of("md", "rst", "adoc").contains(ext) || name.startsWith("readme")) {
            return new Metadata("unknown", Kind.DOCUMENTATION, 1, reason);
        }
        if (name.endsWith(".min.js") || name.endsWith(".generated.ts")) {
            return new Metadata(language, Kind.GENERATED, 1, "GENERATED_FILE");
        }
        double confidence = "unknown".equals(language) ? 0 : 0.9;
        if ("unknown".equals(language) && text.startsWith("#!")) {
            var match = SHEBANG.matcher(text.lines().findFirst().orElse(""));
            if (match.find()) {
                language = switch (match.group().strip().replace("/", "")) {
                    case "node" -> "javascript";
                    case "php" -> "php";
                    case "ruby" -> "ruby";
                    case "bash", "dash", "zsh", "sh" -> "bash";
                    default -> "python";
                };
                confidence = 0.95;
            }
        }
        if ("unknown".equals(language) && text.stripLeading().startsWith("<?php")) {
            language = "php";
            confidence = 0.95;
        }
        if ("unknown".equals(language)) return new Metadata(language, Kind.UNKNOWN, 0, "UNRECOGNIZED_LANGUAGE");
        return new Metadata(language, TEST_PATH.matcher(normalized).find() ? Kind.TEST : Kind.SOURCE,
                confidence, text.isBlank() ? "EMPTY_FILE" : reason);
    }
}
