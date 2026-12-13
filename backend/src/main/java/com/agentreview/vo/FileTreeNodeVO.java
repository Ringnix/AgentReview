package com.agentreview.vo;

/**
 * 文件树节点。
 */
public record FileTreeNodeVO(Long fileId, String path, Integer lineCount, Boolean isJava,
                             Long sizeBytes) {
}
