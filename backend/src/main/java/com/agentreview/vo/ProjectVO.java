package com.agentreview.vo;

import java.time.LocalDateTime;

/**
 * 项目视图。
 */
public record ProjectVO(Long id, String name, String description, String repoUrl, String branch,
                        Long taskCount, LocalDateTime lastTaskAt, LocalDateTime createdAt) {
}
