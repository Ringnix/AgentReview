package com.agentreview.util;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import org.eclipse.jgit.ignore.IgnoreNode;

public final class ProjectIgnore {
    private final Map<String, IgnoreNode> rules = new HashMap<>();

    public ProjectIgnore(Path root, ZipSafeExtractor.ExtractResult archive) throws IOException {
        for (var file : archive.files()) {
            Path relative = Path.of(file.relativePath());
            if (!".gitignore".equals(relative.getFileName().toString())) continue;
            String text;
            try {
                text = FileHashUtil.readText(root.resolve(relative));
            } catch (java.nio.charset.CharacterCodingException ignored) {
                continue;
            }
            IgnoreNode node = new IgnoreNode();
            node.parse(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));
            int end = file.relativePath().lastIndexOf('/') + 1;
            rules.put(file.relativePath().substring(0, end), node);
        }
    }

    public boolean ignores(String path) {
        for (int slash = path.indexOf('/'); slash >= 0; slash = path.indexOf('/', slash + 1)) {
            if (matches(path.substring(0, slash), true)) return true;
        }
        return matches(path, false);
    }

    private boolean matches(String path, boolean directory) {
        int slash = path.lastIndexOf('/');
        while (true) {
            IgnoreNode node = rules.get(path.substring(0, slash + 1));
            if (node != null) {
                var match = node.isIgnored(path.substring(slash + 1), directory);
                if (match == IgnoreNode.MatchResult.IGNORED) return true;
                if (match == IgnoreNode.MatchResult.NOT_IGNORED) return false;
            }
            if (slash < 0) return false;
            slash = path.lastIndexOf('/', slash - 1);
        }
    }
}
