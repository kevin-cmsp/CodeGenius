package com.codegenius.agent;

import com.codegenius.model.TaskContext;
import com.codegenius.service.BailianService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 多模态解析Agent
 * <p>
 * 统一处理附件：
 * - 文档（TXT/MD/DOCX）：提取文本内容
 * - 图片（JPG/PNG/BMP/WEBP）：调用百炼 Qwen-VL 识别
 * - 自动排除 GIF 格式
 * 输出：将原始需求与附件内容合并为增强需求
 * </p>
 */
@Component
public class MultiModalParserAgent {

    private static final Logger log = LoggerFactory.getLogger(MultiModalParserAgent.class);

    private static final List<String> ALLOWED_DOC_EXTENSIONS = List.of("txt", "md", "docx");
    private static final List<String> ALLOWED_IMAGE_EXTENSIONS = List.of("jpg", "jpeg", "png", "bmp", "webp");
    private static final long MAX_IMAGE_SIZE_BYTES = 5 * 1024 * 1024; // 5MB

    private final BailianService bailianService;

    @Value("${bailei.model.vl:qwen-vl-max}")
    private String vlModel;

    public MultiModalParserAgent(BailianService bailianService) {
        this.bailianService = bailianService;
    }

    /**
     * 解析多模态输入，生成增强需求文本
     * 处理流程：
     * 1. 保留原始需求文本
     * 2. 遍历上传的附件列表，根据类型分别解析
     * 3. 合并所有内容为增强需求
     */
    public void parse(TaskContext context) {
        log.info("多模态解析开始: taskId={}", context.getTaskId());

        StringBuilder enhanced = new StringBuilder();
        enhanced.append("=== 原始需求 ===\n");
        enhanced.append(context.getRequirement()).append("\n\n");

        // 获取上传的附件路径列表
        List<String> uploadedPaths = context.getUploadedFilePaths();
        if (uploadedPaths != null && !uploadedPaths.isEmpty()) {
            log.info("处理 {} 个附件", uploadedPaths.size());

            List<String> docContents = new ArrayList<>();
            List<String> imageDescriptions = new ArrayList<>();

            for (String filePath : uploadedPaths) {
                File file = new File(filePath);
                if (!file.exists() || !file.isFile()) {
                    log.warn("附件不存在或不是文件，跳过: {}", filePath);
                    continue;
                }

                String extension = getFileExtension(file.getName());

                try {
                    if (ALLOWED_DOC_EXTENSIONS.contains(extension)) {
                        String content = parseDocument(file);
                        docContents.add("文件 [" + file.getName() + "] 的内容:\n" + content);
                        log.info("文档解析完成: {}", file.getName());

                    } else if (ALLOWED_IMAGE_EXTENSIONS.contains(extension)) {
                        String description = parseImage(file);
                        imageDescriptions.add("图片 [" + file.getName() + "] 的识别结果:\n" + description);
                        log.info("图片识别完成: {}", file.getName());

                    } else {
                        log.warn("不支持的文件格式，跳过: {}", file.getName());
                    }
                } catch (Exception e) {
                    log.error("附件解析失败: {}, 错误: {}", file.getName(), e.getMessage());
                }
            }

            // 拼接文档内容
            if (!docContents.isEmpty()) {
                enhanced.append("=== 附件文档内容 ===\n");
                for (String doc : docContents) {
                    enhanced.append(doc).append("\n\n");
                }
            }

            // 拼接图片识别结果
            if (!imageDescriptions.isEmpty()) {
                enhanced.append("=== 图片识别结果 ===\n");
                for (String desc : imageDescriptions) {
                    enhanced.append(desc).append("\n\n");
                }
            }
        } else {
            log.info("无附件需要处理");
        }

        context.setEnhancedRequirement(enhanced.toString());
        log.info("多模态解析完成: taskId={}, enhancedLength={}", context.getTaskId(), enhanced.length());
    }

    /**
     * 解析文档附件
     */
    public String parseDocument(File file) {
        String extension = getFileExtension(file.getName());
        if (!ALLOWED_DOC_EXTENSIONS.contains(extension)) {
            throw new IllegalArgumentException("不支持的文档格式: " + extension);
        }

        try {
            if ("docx".equals(extension)) {
                return parseDocx(file);
            } else {
                return Files.readString(file.toPath());
            }
        } catch (Exception e) {
            log.error("文档解析失败: {}", file.getName(), e);
            throw new RuntimeException("文档解析失败: " + e.getMessage());
        }
    }

    /**
     * 解析图片附件（调用 Qwen-VL）
     */
    public String parseImage(File file) {
        String extension = getFileExtension(file.getName());
        if (!ALLOWED_IMAGE_EXTENSIONS.contains(extension)) {
            throw new IllegalArgumentException("不支持的图片格式: " + extension + "（仅支持 JPG/PNG/BMP/WEBP）");
        }

        if (file.length() > MAX_IMAGE_SIZE_BYTES) {
            log.warn("图片超过5MB大小限制: {} ({}MB)", file.getName(),
                    file.length() / (1024 * 1024));
            throw new IllegalArgumentException("图片大小超过5MB限制: " + file.getName());
        }

        log.info("调用 Qwen-VL 识别图片: model={}, file={}", vlModel, file.getName());

        String prompt = """
                请仔细分析这张图片，识别其中的所有信息。
                如果是UI设计稿/原型图，请详细描述：
                1. 页面布局结构
                2. 各组件的位置和类型（按钮、输入框、表格、导航等）
                3. 文字内容
                4. 交互逻辑（如果能推断）
                5. 配色方案
                
                如果是流程图/架构图，请描述：
                1. 各节点及其关系
                2. 数据流向
                3. 关键标注文字
                
                如果是其他类型的图片，请描述其完整内容。
                """;

        return bailianService.callVision(vlModel, file, prompt);
    }

    /**
     * 解析 DOCX 文件
     */
    private String parseDocx(File file) {
        try {
            org.apache.poi.xwpf.usermodel.XWPFDocument document =
                    new org.apache.poi.xwpf.usermodel.XWPFDocument(Files.newInputStream(file.toPath()));
            StringBuilder sb = new StringBuilder();

            // 提取段落文本
            for (org.apache.poi.xwpf.usermodel.XWPFParagraph paragraph : document.getParagraphs()) {
                String text = paragraph.getText();
                if (text != null && !text.isBlank()) {
                    sb.append(text).append("\n");
                }
            }

            // 提取表格内容
            for (org.apache.poi.xwpf.usermodel.XWPFTable table : document.getTables()) {
                sb.append("\n[表格内容]\n");
                for (org.apache.poi.xwpf.usermodel.XWPFTableRow row : table.getRows()) {
                    List<String> cells = new ArrayList<>();
                    for (org.apache.poi.xwpf.usermodel.XWPFTableCell cell : row.getTableCells()) {
                        cells.add(cell.getText());
                    }
                    sb.append("| ").append(String.join(" | ", cells)).append(" |\n");
                }
            }

            document.close();
            return sb.toString();
        } catch (Exception e) {
            throw new RuntimeException("DOCX 解析失败: " + e.getMessage(), e);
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

    /**
     * 获取允许的文件扩展名列表
     */
    public List<String> getAllowedExtensions() {
        List<String> all = new ArrayList<>(ALLOWED_DOC_EXTENSIONS);
        all.addAll(ALLOWED_IMAGE_EXTENSIONS);
        return all;
    }
}
