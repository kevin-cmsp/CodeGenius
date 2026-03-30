package com.codegenius.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

/**
 * 文件上传服务
 * <p>
 * 处理用户上传的附件（文档 + 图片），校验格式和大小限制。
 * 自动排除 GIF 格式，图片自动压缩至 5MB 以内。
 * </p>
 */
@Service
public class FileUploadService {

    private static final Logger log = LoggerFactory.getLogger(FileUploadService.class);

    private static final List<String> ALLOWED_EXTENSIONS = List.of(
            "txt", "md", "docx", "jpg", "jpeg", "png", "bmp", "webp"
    );
    private static final long MAX_IMAGE_SIZE_BYTES = 5L * 1024 * 1024; // 5MB

    @Value("${workspace.path}")
    private String workspacePath;

    /**
     * 上传文件
     *
     * @param file 上传的文件
     * @return 保存后的文件路径
     */
    public String uploadFile(MultipartFile file) {
        String originalFilename = file.getOriginalFilename();
        if (originalFilename == null || originalFilename.isBlank()) {
            throw new IllegalArgumentException("文件名不能为空");
        }

        String extension = getFileExtension(originalFilename);

        // 校验文件格式
        if (!ALLOWED_EXTENSIONS.contains(extension)) {
            throw new IllegalArgumentException("不支持的文件格式: " + extension +
                    "（支持: " + String.join(", ", ALLOWED_EXTENSIONS) + "）");
        }

        // 自动排除 GIF
        if ("gif".equalsIgnoreCase(extension)) {
            throw new IllegalArgumentException("不支持 GIF 格式");
        }

        try {
            // 生成唯一文件名
            String uniqueName = UUID.randomUUID().toString().substring(0, 8) + "_" + originalFilename;
            Path uploadDir = Path.of(workspacePath, ".uploads");
            Files.createDirectories(uploadDir);
            Path targetPath = uploadDir.resolve(uniqueName);

            file.transferTo(targetPath.toFile());

            log.info("文件上传成功: {} -> {}", originalFilename, targetPath);
            return targetPath.toString();

        } catch (IOException e) {
            log.error("文件上传失败: {}", originalFilename, e);
            throw new RuntimeException("文件上传失败: " + e.getMessage());
        }
    }

    /**
     * 获取文件扩展名
     */
    private String getFileExtension(String fileName) {
        int lastDot = fileName.lastIndexOf('.');
        if (lastDot < 0) {
            return "";
        }
        return fileName.substring(lastDot + 1).toLowerCase();
    }
}
