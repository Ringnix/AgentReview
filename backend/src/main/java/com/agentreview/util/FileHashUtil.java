package com.agentreview.util;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.apache.commons.codec.digest.DigestUtils;

/**
 * 文件哈希与读取工具。
 *
 * <p>哈希使用 commons-codec 的 DigestUtils，不自行实现 SHA-256。
 */
public final class FileHashUtil {

    private FileHashUtil() {
    }

    public static String sha256Hex(byte[] data) {
        return DigestUtils.sha256Hex(data);
    }

    public static String sha256Hex(Path path) throws IOException {
        try (InputStream in = Files.newInputStream(path)) {
            return DigestUtils.sha256Hex(in);
        }
    }

    public static String readText(Path path) throws IOException {
        return Files.readString(path, StandardCharsets.UTF_8);
    }

    /** 统计行数，文件末尾无换行时也计为一行。 */
    public static int countLines(String content) {
        if (content == null || content.isEmpty()) {
            return 0;
        }
        int lines = 1;
        for (int i = 0; i < content.length(); i++) {
            if (content.charAt(i) == '\n') {
                lines++;
            }
        }
        if (content.endsWith("\n")) {
            lines--;
        }
        return lines;
    }
}
