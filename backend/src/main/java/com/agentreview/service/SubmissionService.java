package com.agentreview.service;

import com.agentreview.common.BizException;
import com.agentreview.common.ErrorCode;
import com.agentreview.config.StorageProperties;
import com.agentreview.config.UploadProperties;
import com.agentreview.dto.SnippetSubmitRequest;
import com.agentreview.entity.CodeProject;
import com.agentreview.entity.CodeSubmission;
import com.agentreview.entity.SubmittedFile;
import com.agentreview.mapper.CodeSubmissionMapper;
import com.agentreview.mapper.SubmittedFileMapper;
import com.agentreview.util.FileHashUtil;
import com.agentreview.util.ZipSafeExtractor;
import com.agentreview.vo.FileContentVO;
import com.agentreview.vo.FileTreeNodeVO;
import com.agentreview.vo.SubmissionVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/**
 * 代码提交与预处理服务。
 *
 * <p>约定：只静态读取与分析代码，**不执行**用户上传的项目代码。
 */
@Service
public class SubmissionService {

    private static final Logger log = LoggerFactory.getLogger(SubmissionService.class);
    private static final String JAVA_SUFFIX = ".java";

    private final CodeSubmissionMapper submissionMapper;
    private final SubmittedFileMapper fileMapper;
    private final ProjectService projectService;
    private final ZipSafeExtractor zipSafeExtractor;
    private final StorageProperties storageProperties;
    private final UploadProperties uploadProperties;

    public SubmissionService(CodeSubmissionMapper submissionMapper,
                             SubmittedFileMapper fileMapper,
                             ProjectService projectService,
                             ZipSafeExtractor zipSafeExtractor,
                             StorageProperties storageProperties,
                             UploadProperties uploadProperties) {
        this.submissionMapper = submissionMapper;
        this.fileMapper = fileMapper;
        this.projectService = projectService;
        this.zipSafeExtractor = zipSafeExtractor;
        this.storageProperties = storageProperties;
        this.uploadProperties = uploadProperties;
    }

    @Transactional(rollbackFor = Exception.class)
    public SubmissionVO uploadZip(Long userId, Long projectId, MultipartFile file) {
        projectService.requireOwned(userId, projectId);
        validateZipFile(file);

        CodeSubmission submission = newSubmission(projectId, "ZIP");
        Path baseDir = submissionDir(submission.getId());
        Path zipPath = baseDir.resolve("upload.zip");

        try {
            Files.createDirectories(baseDir);
            file.transferTo(zipPath.toFile());

            ZipSafeExtractor.ExtractResult extracted = zipSafeExtractor.extract(zipPath, baseDir);
            Files.deleteIfExists(zipPath);

            List<SubmittedFile> saved = persistFiles(submission.getId(), baseDir, extracted);
            return finalizeSubmission(submission, saved, extracted.totalBytes());
        } catch (BizException e) {
            markFailed(submission.getId(), e.getMessage());
            cleanupQuietly(baseDir);
            throw e;
        } catch (IOException e) {
            log.error("ZIP 处理失败 submissionId={}", submission.getId(), e);
            markFailed(submission.getId(), "文件处理失败");
            cleanupQuietly(baseDir);
            throw new BizException(ErrorCode.INTERNAL_ERROR, "文件处理失败");
        }
    }

    @Transactional(rollbackFor = Exception.class)
    public SubmissionVO uploadFiles(Long userId, Long projectId, List<MultipartFile> files) {
        projectService.requireOwned(userId, projectId);
        if (files == null || files.isEmpty()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "未选择任何文件");
        }
        if (files.size() > uploadProperties.maxFiles()) {
            throw new BizException(ErrorCode.UPLOAD_TOO_LARGE,
                    "文件数量超过上限 " + uploadProperties.maxFiles());
        }

        long totalSize = 0L;
        for (MultipartFile f : files) {
            validateJavaFile(f);
            totalSize += f.getSize();
        }
        checkTotalSize(totalSize);

        CodeSubmission submission = newSubmission(projectId, "FILES");
        Path baseDir = submissionDir(submission.getId());
        List<SubmittedFile> saved = new ArrayList<>();

        try {
            Files.createDirectories(baseDir);
            for (MultipartFile f : files) {
                String safeName = Paths.get(f.getOriginalFilename() == null ? "Unnamed.java"
                        : f.getOriginalFilename()).getFileName().toString();
                Path target = baseDir.resolve(safeName).normalize();
                if (!target.startsWith(baseDir)) {
                    throw new BizException(ErrorCode.ZIP_UNSAFE, "文件名非法");
                }
                f.transferTo(target.toFile());
                saved.add(buildFileRow(submission.getId(), baseDir, target));
            }
            return finalizeSubmission(submission, saved, totalSize);
        } catch (BizException e) {
            markFailed(submission.getId(), e.getMessage());
            cleanupQuietly(baseDir);
            throw e;
        } catch (IOException e) {
            log.error("文件保存失败 submissionId={}", submission.getId(), e);
            markFailed(submission.getId(), "文件处理失败");
            cleanupQuietly(baseDir);
            throw new BizException(ErrorCode.INTERNAL_ERROR, "文件处理失败");
        }
    }

    @Transactional(rollbackFor = Exception.class)
    public SubmissionVO submitSnippet(Long userId, SnippetSubmitRequest request) {
        projectService.requireOwned(userId, request.projectId());
        if (!request.fileName().endsWith(JAVA_SUFFIX)) {
            throw new BizException(ErrorCode.UPLOAD_TYPE_UNSUPPORTED, "代码片段文件名必须以 .java 结尾");
        }
        byte[] bytes = request.code().getBytes(StandardCharsets.UTF_8);
        if (bytes.length > uploadProperties.maxFileSizeBytes()) {
            throw new BizException(ErrorCode.UPLOAD_TOO_LARGE, "代码片段超过单文件上限");
        }

        CodeSubmission submission = newSubmission(request.projectId(), "SNIPPET");
        submission.setSnippetText(request.code());
        submission.setSnippetFilename(request.fileName());
        submission.setStoragePath(null);

        SubmittedFile fileRow = new SubmittedFile();
        fileRow.setSubmissionId(submission.getId());
        fileRow.setFilePath(request.fileName());
        fileRow.setFileName(request.fileName());
        fileRow.setIsJava(true);
        fileRow.setLineCount(FileHashUtil.countLines(request.code()));
        fileRow.setSizeBytes((long) bytes.length);
        fileRow.setContentHash(FileHashUtil.sha256Hex(bytes));
        fileRow.setCreatedAt(LocalDateTime.now());

        submission.setFileCount(1);
        submission.setJavaFileCount(1);
        submission.setTotalSize((long) bytes.length);
        submission.setStatus("READY");
        submissionMapper.updateById(submission);
        fileMapper.insert(fileRow);

        return toVO(submission, List.of(fileRow));
    }

    public SubmissionVO detail(Long userId, Long submissionId) {
        CodeSubmission submission = requireOwned(userId, submissionId);
        List<SubmittedFile> files = fileMapper.selectList(
                new LambdaQueryWrapper<SubmittedFile>().eq(SubmittedFile::getSubmissionId, submissionId)
                        .orderByAsc(SubmittedFile::getFilePath));
        return toVO(submission, files);
    }

    public FileContentVO fileContent(Long userId, Long submissionId, Long fileId) {
        CodeSubmission submission = requireOwned(userId, submissionId);
        SubmittedFile file = fileMapper.selectById(fileId);
        if (file == null || !file.getSubmissionId().equals(submissionId)) {
            throw new BizException(ErrorCode.FILE_NOT_FOUND);
        }

        if (file.getSizeBytes() != null && file.getSizeBytes() > uploadProperties.maxFileSizeBytes()) {
            return new FileContentVO(file.getId(), file.getFilePath(), file.getLineCount(),
                    file.getSizeBytes(), true, null);
        }

        String content;
        try {
            if ("SNIPPET".equalsIgnoreCase(submission.getSubmitType())) {
                content = submission.getSnippetText();
            } else {
                Path baseDir = submissionDir(submission.getId());
                Path target = baseDir.resolve(file.getFilePath()).normalize();
                if (!target.startsWith(baseDir)) {
                    throw new BizException(ErrorCode.FILE_NOT_FOUND);
                }
                content = FileHashUtil.readText(target);
            }
        } catch (IOException e) {
            log.error("读取文件失败 fileId={}", fileId, e);
            throw new BizException(ErrorCode.FILE_NOT_FOUND, "文件内容无法读取");
        }

        return new FileContentVO(file.getId(), file.getFilePath(), file.getLineCount(),
                file.getSizeBytes(), false, content);
    }

    /** 校验提交归属：经由项目归属判断。 */
    public CodeSubmission requireOwned(Long userId, Long submissionId) {
        CodeSubmission submission = submissionMapper.selectById(submissionId);
        if (submission == null) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
        CodeProject project = projectService.requireOwned(userId, submission.getProjectId());
        if (project == null) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
        return submission;
    }

    private CodeSubmission newSubmission(Long projectId, String submitType) {
        CodeSubmission submission = new CodeSubmission();
        submission.setProjectId(projectId);
        submission.setSubmitType(submitType);
        submission.setStatus("PENDING");
        submission.setFileCount(0);
        submission.setJavaFileCount(0);
        submission.setTotalSize(0L);
        submission.setCreatedAt(LocalDateTime.now());
        submissionMapper.insert(submission);
        submission.setStoragePath("submissions/" + submission.getId());
        submissionMapper.updateById(submission);
        return submission;
    }

    private List<SubmittedFile> persistFiles(Long submissionId, Path baseDir,
                                             ZipSafeExtractor.ExtractResult extracted) throws IOException {
        List<SubmittedFile> rows = new ArrayList<>();
        for (ZipSafeExtractor.ExtractedFile f : extracted.files()) {
            Path target = baseDir.resolve(f.relativePath()).normalize();
            if (!target.startsWith(baseDir)) {
                throw new BizException(ErrorCode.ZIP_UNSAFE, "压缩包条目越出目标目录");
            }
            rows.add(buildFileRow(submissionId, baseDir, target));
        }
        return rows;
    }

    private SubmittedFile buildFileRow(Long submissionId, Path baseDir, Path target) throws IOException {
        String relative = baseDir.relativize(target).toString().replace('\\', '/');
        boolean isJava = relative.toLowerCase().endsWith(JAVA_SUFFIX);

        SubmittedFile row = new SubmittedFile();
        row.setSubmissionId(submissionId);
        row.setFilePath(relative);
        row.setFileName(target.getFileName().toString());
        row.setIsJava(isJava);
        row.setSizeBytes(Files.size(target));
        row.setLineCount(0);
        row.setContentHash(FileHashUtil.sha256Hex(target));
        row.setCreatedAt(LocalDateTime.now());

        if (isJava) {
            String content = FileHashUtil.readText(target);
            row.setLineCount(FileHashUtil.countLines(content));
        }
        return row;
    }

    private SubmissionVO finalizeSubmission(CodeSubmission submission, List<SubmittedFile> files,
                                            long totalSize) {
        List<SubmittedFile> javaFiles = files.stream()
                .filter(f -> Boolean.TRUE.equals(f.getIsJava()))
                .toList();

        if (javaFiles.isEmpty()) {
            markFailed(submission.getId(), "提交中无可评审的 Java 文件");
            cleanupQuietly(submissionDir(submission.getId()));
            throw new BizException(ErrorCode.NO_JAVA_FILE);
        }

        for (SubmittedFile row : files) {
            fileMapper.insert(row);
        }

        submission.setFileCount(files.size());
        submission.setJavaFileCount(javaFiles.size());
        submission.setTotalSize(totalSize);
        submission.setStatus("READY");
        submission.setErrorMessage(null);
        submissionMapper.updateById(submission);

        List<SubmittedFile> reloaded = fileMapper.selectList(
                new LambdaQueryWrapper<SubmittedFile>().eq(SubmittedFile::getSubmissionId, submission.getId())
                        .orderByAsc(SubmittedFile::getFilePath));
        return toVO(submission, reloaded);
    }

    private void markFailed(Long submissionId, String message) {
        CodeSubmission update = new CodeSubmission();
        update.setId(submissionId);
        update.setStatus("FAILED");
        update.setErrorMessage(message == null ? "处理失败" : truncate(message, 500));
        submissionMapper.updateById(update);
    }

    private void validateZipFile(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "未选择文件");
        }
        String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename();
        if (!name.toLowerCase().endsWith(".zip")) {
            throw new BizException(ErrorCode.UPLOAD_TYPE_UNSUPPORTED, "仅支持 .zip 压缩包");
        }
        if (file.getSize() > uploadProperties.maxTotalSizeBytes()) {
            throw new BizException(ErrorCode.UPLOAD_TOO_LARGE,
                    "压缩包超过上限 " + uploadProperties.maxTotalSizeBytes() + " 字节");
        }
    }

    private void validateJavaFile(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "存在空文件");
        }
        String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename();
        if (!name.toLowerCase().endsWith(JAVA_SUFFIX)) {
            throw new BizException(ErrorCode.UPLOAD_TYPE_UNSUPPORTED, "仅支持 .java 文件：" + name);
        }
        if (file.getSize() > uploadProperties.maxFileSizeBytes()) {
            throw new BizException(ErrorCode.UPLOAD_TOO_LARGE,
                    "单个文件超过上限：" + name);
        }
    }

    private void checkTotalSize(long totalSize) {
        if (totalSize > uploadProperties.maxTotalSizeBytes()) {
            throw new BizException(ErrorCode.UPLOAD_TOO_LARGE,
                    "上传总体积超过上限 " + uploadProperties.maxTotalSizeBytes() + " 字节");
        }
    }

    private Path submissionDir(Long submissionId) {
        return storageProperties.rootPath().resolve("submissions").resolve(String.valueOf(submissionId));
    }

    private void cleanupQuietly(Path dir) {
        try {
            if (Files.exists(dir)) {
                try (var walk = Files.walk(dir)) {
                    walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                        try {
                            Files.deleteIfExists(p);
                        } catch (IOException ignored) {
                            // 清理失败不影响主流程
                        }
                    });
                }
            }
        } catch (IOException e) {
            log.warn("清理目录失败 dir={}", dir);
        }
    }

    private String truncate(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }

    private SubmissionVO toVO(CodeSubmission s, List<SubmittedFile> files) {
        List<FileTreeNodeVO> tree = files.stream()
                .map(f -> new FileTreeNodeVO(f.getId(), f.getFilePath(), f.getLineCount(),
                        f.getIsJava(), f.getSizeBytes()))
                .toList();
        return new SubmissionVO(s.getId(), s.getProjectId(), s.getSubmitType(), s.getStatus(),
                s.getFileCount(), s.getJavaFileCount(), s.getTotalSize(), s.getErrorMessage(),
                s.getCreatedAt(), tree);
    }
}
