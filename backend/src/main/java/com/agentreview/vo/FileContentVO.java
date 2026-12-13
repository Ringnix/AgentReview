package com.agentreview.vo;

/**
 * 文件内容视图。单文件超限时 content 为空，仅返回元数据。
 */
public record FileContentVO(Long fileId, String filePath, Integer lineCount, Long sizeBytes,
                            Boolean contentTruncated, String content) {
}
