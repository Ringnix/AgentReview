package com.agentreview.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/**
 * 提交内的文件清单与预处理元数据。
 */
@TableName("submitted_file")
public class SubmittedFile {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long submissionId;
    /** 提交内相对路径。 */
    private String filePath;
    private String fileName;
    private Boolean isJava;
    private String language;
    private String fileKind;
    private Boolean reviewable;
    private Double detectionConfidence;
    private String ignoreReason;
    private Integer lineCount;
    private Long sizeBytes;
    /** SHA-256，用于证据核验。 */
    private String contentHash;
    private LocalDateTime createdAt;


    public String getLanguage() {
        return language;
    }

    public void setLanguage(String language) {
        this.language = language;
    }

    public String getFileKind() {
        return fileKind;
    }

    public void setFileKind(String fileKind) {
        this.fileKind = fileKind;
    }

    public Boolean getReviewable() {
        return reviewable;
    }

    public void setReviewable(Boolean reviewable) {
        this.reviewable = reviewable;
    }

    public Double getDetectionConfidence() {
        return detectionConfidence;
    }

    public void setDetectionConfidence(Double detectionConfidence) {
        this.detectionConfidence = detectionConfidence;
    }

    public String getIgnoreReason() {
        return ignoreReason;
    }

    public void setIgnoreReason(String ignoreReason) {
        this.ignoreReason = ignoreReason;
    }

    public String languageId() { return language == null ? Boolean.TRUE.equals(isJava) ? "java" : "unknown" : language; }

    public String kind() { return fileKind == null ? Boolean.TRUE.equals(isJava) ? "SOURCE" : "UNKNOWN" : fileKind; }

    public boolean canReview() { return reviewable == null ? Boolean.TRUE.equals(isJava) : reviewable; }

    public boolean isProjectContext() {
        return ignoreReason == null && java.util.Set.of("CONFIG", "BUILD_MANIFEST", "DOCUMENTATION").contains(kind());
    }

    public boolean selectable() { return canReview() || "GITIGNORE".equals(ignoreReason)
            && ("SOURCE".equals(kind()) || "TEST".equals(kind())); }

    public boolean isRuleTarget() { return selectable() && "java".equals(languageId()); }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getSubmissionId() {
        return submissionId;
    }

    public void setSubmissionId(Long submissionId) {
        this.submissionId = submissionId;
    }

    public String getFilePath() {
        return filePath;
    }

    public void setFilePath(String filePath) {
        this.filePath = filePath;
    }

    public String getFileName() {
        return fileName;
    }

    public void setFileName(String fileName) {
        this.fileName = fileName;
    }

    public Boolean getIsJava() {
        return isJava;
    }

    public void setIsJava(Boolean isJava) {
        this.isJava = isJava;
    }

    public Integer getLineCount() {
        return lineCount;
    }

    public void setLineCount(Integer lineCount) {
        this.lineCount = lineCount;
    }

    public Long getSizeBytes() {
        return sizeBytes;
    }

    public void setSizeBytes(Long sizeBytes) {
        this.sizeBytes = sizeBytes;
    }

    public String getContentHash() {
        return contentHash;
    }

    public void setContentHash(String contentHash) {
        this.contentHash = contentHash;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
