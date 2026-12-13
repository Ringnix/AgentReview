package com.agentreview.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/**
 * 代码提交记录。
 */
@TableName("code_submission")
public class CodeSubmission {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long projectId;
    /** ZIP / FILES / SNIPPET */
    private String submitType;
    /** PENDING / READY / FAILED */
    private String status;
    private Integer fileCount;
    private Integer javaFileCount;
    private Long totalSize;
    /** 隔离目录下的相对路径。 */
    private String storagePath;
    private String snippetText;
    private String snippetFilename;
    private String errorMessage;
    private LocalDateTime createdAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getProjectId() {
        return projectId;
    }

    public void setProjectId(Long projectId) {
        this.projectId = projectId;
    }

    public String getSubmitType() {
        return submitType;
    }

    public void setSubmitType(String submitType) {
        this.submitType = submitType;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public Integer getFileCount() {
        return fileCount;
    }

    public void setFileCount(Integer fileCount) {
        this.fileCount = fileCount;
    }

    public Integer getJavaFileCount() {
        return javaFileCount;
    }

    public void setJavaFileCount(Integer javaFileCount) {
        this.javaFileCount = javaFileCount;
    }

    public Long getTotalSize() {
        return totalSize;
    }

    public void setTotalSize(Long totalSize) {
        this.totalSize = totalSize;
    }

    public String getStoragePath() {
        return storagePath;
    }

    public void setStoragePath(String storagePath) {
        this.storagePath = storagePath;
    }

    public String getSnippetText() {
        return snippetText;
    }

    public void setSnippetText(String snippetText) {
        this.snippetText = snippetText;
    }

    public String getSnippetFilename() {
        return snippetFilename;
    }

    public void setSnippetFilename(String snippetFilename) {
        this.snippetFilename = snippetFilename;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public void setErrorMessage(String errorMessage) {
        this.errorMessage = errorMessage;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
