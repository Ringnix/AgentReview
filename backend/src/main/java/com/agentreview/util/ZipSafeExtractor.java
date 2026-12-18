package com.agentreview.util;

import com.agentreview.common.BizException;
import com.agentreview.common.ErrorCode;
import com.agentreview.config.UploadProperties;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import org.apache.commons.compress.archivers.ArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipFile;
import org.apache.commons.compress.archivers.zip.ZipFile;
import org.springframework.stereotype.Component;

/**
 * 安全 ZIP 解压。
 *
 * <p>ZIP 格式解析使用成熟库 Apache Commons Compress；安全校验（路径穿越、压缩炸弹、
 * 符号链接、条目数与体积上限）在此显式实现——Commons Compress 不提供完整防护。
 *
 * <p>约定：发现任一不安全条目时**拒绝整个压缩包**，不做部分解压。
 */
@Component
public class ZipSafeExtractor {

    private final UploadProperties properties;

    public ZipSafeExtractor(UploadProperties properties) {
        this.properties = properties;
    }

    /** 解压结果。 */
    public record ExtractResult(List<ExtractedFile> files, int totalEntries, long totalBytes) {
    }

    /** 单个解压出的文件。 */
    public record ExtractedFile(String relativePath, long sizeBytes) {
    }

    /**
     * 将 zip 解压到 targetDir。
     *
     * @param zipPath   压缩包路径
     * @param targetDir 目标目录（必须已存在）
     * @throws BizException 压缩包不安全或超限时抛出
     */
    public ExtractResult extract(Path zipPath, Path targetDir) {
        Path root = targetDir.toAbsolutePath().normalize();
        List<ExtractedFile> files = new ArrayList<>();
        long totalBytes = 0L;
        int entryCount = 0;

        try (ZipFile archive = ZipFile.builder().setPath(zipPath).get()) {
            var entries = archive.getEntries();
            while (entries.hasMoreElements()) {
                ZipArchiveEntry entry = entries.nextElement();
                entryCount++;
                checkEntryCount(entryCount);
                String name = entry.getName();

                String relative = safeRelativePath(entry.isDirectory() && name.endsWith("/")
                        ? name.substring(0, name.length() - 1) : name);

                if (isSymLink(entry)) {
                    throw new BizException(ErrorCode.ZIP_UNSAFE, "压缩包包含符号链接，已拒绝");
                }
                if (entry.isDirectory()) {
                    continue;
                }
                if (!archive.canReadEntryData(entry)) {
                    throw new BizException(ErrorCode.ZIP_UNSAFE, "压缩包条目使用不支持的格式");
                }

                Path resolved = resolveSafely(root, relative);
                Files.createDirectories(resolved.getParent());

                long written;
                try (InputStream input = archive.getInputStream(entry)) {
                    written = writeEntry(input, resolved);
                }
                totalBytes += written;
                checkUncompressedSize(totalBytes);

                files.add(new ExtractedFile(toRelative(root, resolved), written));
            }
        } catch (BizException e) {
            throw e;
        } catch (IOException e) {
            throw new BizException(ErrorCode.ZIP_UNSAFE, "压缩包读取失败：" + e.getMessage());
        }

        if (files.isEmpty()) {
            throw new BizException(ErrorCode.ZIP_UNSAFE, "压缩包中没有可读取的文件");
        }
        return new ExtractResult(files, entryCount, totalBytes);
    }

    /** 校验条目名：拒绝绝对路径与父目录穿越。 */
    public static String safeRelativePath(String name) {
        if (name == null || name.isBlank() || name.length() > 500) {
            throw new BizException(ErrorCode.ZIP_UNSAFE, "文件路径为空或超过长度上限");
        }
        String normalized = name.replace('\\', '/');
        String[] segments = normalized.split("/", -1);
        if (segments.length > 32) {
            throw new BizException(ErrorCode.ZIP_UNSAFE, "文件目录超过 32 层");
        }
        for (String segment : segments) {
            if (segment.isBlank() || segment.length() > 255 || segment.endsWith(".")
                    || segment.endsWith(" ") || segment.matches(".*[<>:\"|?*\\p{Cntrl}].*")
                    || segment.matches("(?i)(CON|PRN|AUX|NUL|COM[1-9¹²³]|LPT[1-9¹²³])(?:\\..*)?")) {
                throw new BizException(ErrorCode.ZIP_UNSAFE, "文件路径包含非法名称");
            }
        }
        return normalized;
    }

    /** 解析目标路径并确保其位于 root 之内。 */
    private Path resolveSafely(Path root, String name) {
        Path resolved = root.resolve(name.replace('\\', '/')).normalize();
        if (!resolved.startsWith(root)) {
            throw new BizException(ErrorCode.ZIP_UNSAFE, "压缩包条目越出目标目录，已拒绝");
        }
        return resolved;
    }

    /** Commons Compress 的 ZipArchiveEntry 符号链接标识（Unix 外部属性）。 */
    private boolean isSymLink(ArchiveEntry entry) {
        if (entry instanceof ZipArchiveEntry zipEntry) {
            return zipEntry.isUnixSymlink();
        }
        return false;
    }

    private long writeEntry(InputStream in, Path target) throws IOException {
        long written = 0L;
        byte[] buffer = new byte[8192];
        try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(target, java.nio.file.StandardOpenOption.CREATE_NEW,
                java.nio.file.StandardOpenOption.WRITE))) {
            int n;
            while ((n = in.read(buffer)) > 0) {
                written += n;
                if (written > properties.maxFileSizeBytes()) {
                    throw new BizException(ErrorCode.UPLOAD_TOO_LARGE, "压缩包内单个文件超限");
                }
                out.write(buffer, 0, n);
            }
        }
        return written;
    }

    private void checkEntryCount(int count) {
        if (count > properties.maxZipEntries()) {
            throw new BizException(ErrorCode.UPLOAD_TOO_LARGE,
                    "压缩包条目数超过上限 " + properties.maxZipEntries());
        }
    }

    private void checkUncompressedSize(long total) {
        if (total > properties.maxUncompressedSizeBytes()) {
            throw new BizException(ErrorCode.UPLOAD_TOO_LARGE,
                    "解压后总体积超过上限 " + properties.maxUncompressedSizeBytes() + " 字节");
        }
    }

    private String toRelative(Path root, Path file) {
        return root.relativize(file).toString().replace('\\', '/');
    }

    /**
     * 供测试与校验使用的路径安全性判断。
     *
     * @return 目标路径是否位于 root 内
     */
    public static boolean isInside(Path root, String entryName) {
        try {
            Path normalizedRoot = root.toAbsolutePath().normalize();
            Path resolved = normalizedRoot.resolve(entryName.replace('\\', '/')).normalize();
            return resolved.startsWith(normalizedRoot)
                    && !Paths.get(entryName.replace('\\', '/')).isAbsolute();
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** 保留：供需要读取条目元信息的场景使用。 */
    public ZipFile openZip(Path zipPath) throws IOException {
        return ZipFile.builder().setPath(zipPath).get();
    }
}
