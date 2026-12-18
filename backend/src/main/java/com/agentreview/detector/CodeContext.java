package com.agentreview.detector;

import java.util.List;

/**
 * 待分析的代码上下文。两种模式共用。
 *
 * @param fileId      数据库中的文件 ID
 * @param filePath    提交内相对路径
 * @param content     文件完整内容
 * @param lineCount   行数
 * @param contentHash SHA-256，用于证据核验
 */
public record CodeContext(Long fileId, String filePath, String content, int lineCount,
                          String contentHash, String language, String fileKind, boolean target) {
    public CodeContext(Long fileId, String filePath, String content, int lineCount, String contentHash) {
        this(fileId, filePath, content, lineCount, contentHash, "java", "SOURCE", true);
    }


    private static final List<String> EMPTY = List.of();

    /** 取指定行（从 1 开始），越界返回 null。 */
    public String line(int lineNo) {
        if (lineNo < 1 || lineNo > lineCount) {
            return null;
        }
        String[] lines = content.split("\n", -1);
        if (lineNo > lines.length) {
            return null;
        }
        return lines[lineNo - 1];
    }

    /** 取 [start, end] 区间原文，越界时自动裁剪。 */
    public String lines(int start, int end) {
        if (content == null || content.isEmpty()) {
            return "";
        }
        String[] all = content.split("\n", -1);
        int from = Math.max(1, start);
        int to = Math.min(all.length, Math.max(end, start));
        if (from > to) {
            return "";
        }
        return String.join("\n", java.util.Arrays.copyOfRange(all, from - 1, to));
    }

    /** 文件名（不含目录）。 */
    public String fileName() {
        int idx = filePath.lastIndexOf('/');
        return idx >= 0 ? filePath.substring(idx + 1) : filePath;
    }

    public static List<String> emptyLines() {
        return EMPTY;
    }
}
