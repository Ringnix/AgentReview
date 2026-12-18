package com.agentreview.vo;

/**
 * 文件树节点。
 */
public record FileTreeNodeVO(Long fileId, String path, Integer lineCount, Boolean isJava,
                             Long sizeBytes, String language, String fileKind, boolean reviewable,
                             Double detectionConfidence, String contentHash, String ignoreReason,
                             String fileName, String parseStatus) {
}
