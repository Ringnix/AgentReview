package com.agentreview.vo;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 代码提交视图。
 */
public record SubmissionVO(Long submissionId, Long projectId, String submitType, String status,
                           Integer fileCount, Integer javaFileCount, Long totalSize,
                           String errorMessage, LocalDateTime createdAt,
                           List<FileTreeNodeVO> fileTree, long reviewableFileCount) {
}
