package com.codegenius.agent;

import com.codegenius.model.TaskContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Stream;

/**
 * 工程分析Agent
 * <p>
 * 扫描用户目标项目工作空间，通过解析 pom.xml 和 package.json 获取技术栈详情。
 * 同时使用 SourceCodeAnalyzer 深度分析源代码 AST（类结构、方法签名、API 路径），
 * 并根据需求关键词匹配相关代码文件，输出完整的技术栈分析报告和代码知识图谱。
 * </p>
 */
@Component
public class ProjectAnalysisAgent {

    private static final Logger log = LoggerFactory.getLogger(ProjectAnalysisAgent.class);

    private final SourceCodeAnalyzer sourceCodeAnalyzer;

    @Value("${workspace.path}")
    private String workspacePath;

    public ProjectAnalysisAgent(SourceCodeAnalyzer sourceCodeAnalyzer) {
        this.sourceCodeAnalyzer = sourceCodeAnalyzer;
    }

    /**
     * 分析项目结构，结果存入 TaskContext
     */
    public void analyze(TaskContext context) {
        log.info("工程分析开始: taskId={}, path={}", context.getTaskId(), context.getProjectPath());

        String projectPath = context.getProjectPath();
        if (projectPath == null || projectPath.isBlank()) {
            projectPath = workspacePath;
        }

        Map<String, Object> analysis = new LinkedHashMap<>();
        File projectDir = new File(projectPath);

        if (!projectDir.exists()) {
            log.info("项目目录不存在，将作为新项目处理: {}", projectPath);
            analysis.put("isNewProject", true);
            analysis.put("projectPath", projectPath);
            context.setProjectAnalysis(analysis);
            return;
        }

        analysis.put("isNewProject", false);
        analysis.put("projectPath", projectPath);

        // 检测后端技术栈
        File pomFile = findFile(projectDir, "pom.xml");
        if (pomFile != null) {
            Map<String, Object> backendInfo = analyzeBackendPom(pomFile);
            analysis.put("backend", backendInfo);
        }

        // 检测 Gradle 项目
        File gradleFile = findFile(projectDir, "build.gradle");
        if (gradleFile != null && pomFile == null) {
            analysis.put("backend", Map.of("buildTool", "Gradle", "buildFile", gradleFile.getAbsolutePath()));
        }

        // 检测前端技术栈
        File packageJson = findFile(projectDir, "package.json");
        if (packageJson != null) {
            Map<String, Object> frontendInfo = analyzeFrontendPackageJson(packageJson);
            analysis.put("frontend", frontendInfo);
        }

        // 检测数据库脚本
        List<String> sqlFiles = findFilesByExtension(projectDir, "sql");
        if (!sqlFiles.isEmpty()) {
            analysis.put("sqlFiles", sqlFiles);
            analysis.put("hasDbScripts", true);
        }

        // 扫描目录结构
        List<String> structure = scanDirectoryStructure(projectDir, 3);
        analysis.put("directoryStructure", structure);

        // 深度源代码 AST 分析
        File backendSrc = findSourceDir(projectDir, "src/main/java");
        if (backendSrc != null && backendSrc.exists()) {
            Map<String, Object> javaKnowledge = sourceCodeAnalyzer.analyzeJavaSources(backendSrc);
            analysis.put("javaCodeKnowledge", javaKnowledge);
        }

        File frontendSrc = findSourceDir(projectDir, "src");
        if (frontendSrc != null && frontendSrc.exists() && packageJson != null) {
            Map<String, Object> tsKnowledge = sourceCodeAnalyzer.analyzeTypeScriptSources(
                    frontendSrc.getParentFile());
            analysis.put("frontendCodeKnowledge", tsKnowledge);
        }

        // 根据需求关键词搜索相关代码文件
        String requirement = context.getRequirement();
        if (requirement != null && !requirement.isBlank()) {
            List<String> keywords = extractKeywords(requirement);
            if (!keywords.isEmpty()) {
                Map<String, String> relevantFiles = sourceCodeAnalyzer.searchRelevantFiles(projectDir, keywords);
                analysis.put("relevantFiles", relevantFiles);
                analysis.put("relevantFileCount", relevantFiles.size());
            }
        }

        context.setProjectAnalysis(analysis);
        log.info("工程分析完成: taskId={}, analysisKeys={}", context.getTaskId(), analysis.keySet());
    }

    /**
     * 解析 pom.xml 提取 Maven 项目详细信息
     */
    private Map<String, Object> analyzeBackendPom(File pomFile) {
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("buildTool", "Maven");
        info.put("buildFile", pomFile.getAbsolutePath());

        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            // 禁用外部实体以防 XXE 攻击
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            DocumentBuilder builder = factory.newDocumentBuilder();
            Document doc = builder.parse(pomFile);
            doc.getDocumentElement().normalize();

            // 提取 groupId, artifactId, version
            info.put("groupId", getElementText(doc, "groupId"));
            info.put("artifactId", getElementText(doc, "artifactId"));
            info.put("version", getElementText(doc, "version"));

            // 检测 Java 版本
            String javaVersion = getPropertyValue(doc, "java.version");
            if (javaVersion == null) {
                javaVersion = getPropertyValue(doc, "maven.compiler.source");
            }
            if (javaVersion != null) {
                info.put("javaVersion", javaVersion);
            }

            // 提取 Spring Boot 版本（从 parent）
            NodeList parents = doc.getElementsByTagName("parent");
            if (parents.getLength() > 0) {
                Element parent = (Element) parents.item(0);
                String parentArtifact = getChildText(parent, "artifactId");
                String parentVersion = getChildText(parent, "version");
                if ("spring-boot-starter-parent".equals(parentArtifact)) {
                    info.put("springBootVersion", parentVersion);
                    info.put("framework", "Spring Boot");
                }
            }

            // 提取依赖列表
            List<String> dependencies = new ArrayList<>();
            NodeList deps = doc.getElementsByTagName("dependency");
            for (int i = 0; i < deps.getLength(); i++) {
                Element dep = (Element) deps.item(i);
                String groupIdStr = getChildText(dep, "groupId");
                String artifactIdStr = getChildText(dep, "artifactId");
                if (groupIdStr != null && artifactIdStr != null) {
                    dependencies.add(groupIdStr + ":" + artifactIdStr);
                }
            }
            info.put("dependencies", dependencies);
            info.put("language", "Java");

        } catch (Exception e) {
            log.error("pom.xml 解析失败: {}", pomFile.getAbsolutePath(), e);
            info.put("parseError", e.getMessage());
        }

        return info;
    }

    /**
     * 解析 package.json 提取前端项目详细信息
     */
    private Map<String, Object> analyzeFrontendPackageJson(File packageJsonFile) {
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("language", "TypeScript/JavaScript");
        info.put("buildFile", packageJsonFile.getAbsolutePath());

        try {
            String content = Files.readString(packageJsonFile.toPath());

            // 简易 JSON 解析（不引入额外 JSON 库，通过正则提取关键字段）
            info.put("name", extractJsonStringValue(content, "name"));
            info.put("version", extractJsonStringValue(content, "version"));

            // 检测框架
            if (content.contains("\"vue\"")) {
                info.put("framework", "Vue");
                info.put("vueVersion", extractJsonStringValue(content, "vue"));
            }
            if (content.contains("\"react\"")) {
                info.put("framework", "React");
            }

            // 检测构建工具
            if (content.contains("\"vite\"")) {
                info.put("buildTool", "Vite");
            } else if (content.contains("\"webpack\"")) {
                info.put("buildTool", "Webpack");
            }

            // 检测 TypeScript
            if (content.contains("\"typescript\"")) {
                info.put("typescript", true);
                info.put("tsVersion", extractJsonStringValue(content, "typescript"));
            }

            // 检测 UI 库
            if (content.contains("\"element-plus\"")) {
                info.put("uiLibrary", "Element Plus");
            } else if (content.contains("\"ant-design-vue\"")) {
                info.put("uiLibrary", "Ant Design Vue");
            }

            // 检测状态管理
            if (content.contains("\"pinia\"")) {
                info.put("stateManagement", "Pinia");
            } else if (content.contains("\"vuex\"")) {
                info.put("stateManagement", "Vuex");
            }

            // 提取 scripts
            Map<String, String> scripts = extractJsonObject(content, "scripts");
            if (!scripts.isEmpty()) {
                info.put("scripts", scripts);
            }

        } catch (Exception e) {
            log.error("package.json 解析失败: {}", packageJsonFile.getAbsolutePath(), e);
            info.put("parseError", e.getMessage());
        }

        return info;
    }

    /**
     * 从 XML Document 获取第一个匹配元素的文本内容
     */
    private String getElementText(Document doc, String tagName) {
        NodeList list = doc.getDocumentElement().getChildNodes();
        for (int i = 0; i < list.getLength(); i++) {
            if (list.item(i) instanceof Element el && el.getTagName().equals(tagName)) {
                return el.getTextContent().trim();
            }
        }
        return null;
    }

    /**
     * 从 XML Element 获取子元素文本
     */
    private String getChildText(Element parent, String tagName) {
        NodeList list = parent.getElementsByTagName(tagName);
        if (list.getLength() > 0) {
            return list.item(0).getTextContent().trim();
        }
        return null;
    }

    /**
     * 从 properties 节点获取属性值
     */
    private String getPropertyValue(Document doc, String propertyName) {
        NodeList propsList = doc.getElementsByTagName("properties");
        if (propsList.getLength() > 0) {
            Element props = (Element) propsList.item(0);
            NodeList propNodes = props.getElementsByTagName(propertyName);
            if (propNodes.getLength() > 0) {
                return propNodes.item(0).getTextContent().trim();
            }
        }
        return null;
    }

    /**
     * 从 JSON 字符串中简易提取 string 类型的值
     */
    private String extractJsonStringValue(String json, String key) {
        String pattern = "\"" + key + "\"\\s*:\\s*\"([^\"]+)\"";
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile(pattern).matcher(json);
        if (matcher.find()) {
            return matcher.group(1);
        }
        return null;
    }

    /**
     * 从 JSON 字符串中简易提取对象内的键值对
     */
    private Map<String, String> extractJsonObject(String json, String key) {
        Map<String, String> result = new LinkedHashMap<>();
        String pattern = "\"" + key + "\"\\s*:\\s*\\{([^}]+)\\}";
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile(pattern).matcher(json);
        if (matcher.find()) {
            String objContent = matcher.group(1);
            java.util.regex.Matcher kvMatcher = java.util.regex.Pattern
                    .compile("\"([^\"]+)\"\\s*:\\s*\"([^\"]+)\"")
                    .matcher(objContent);
            while (kvMatcher.find()) {
                result.put(kvMatcher.group(1), kvMatcher.group(2));
            }
        }
        return result;
    }

    /**
     * 在目录树中查找指定文件名
     */
    private File findFile(File dir, String fileName) {
        File direct = new File(dir, fileName);
        if (direct.exists()) {
            return direct;
        }
        // 查找子目录（最多深入2层）
        File[] subdirs = dir.listFiles(File::isDirectory);
        if (subdirs != null) {
            for (File subdir : subdirs) {
                File sub = new File(subdir, fileName);
                if (sub.exists()) {
                    return sub;
                }
            }
        }
        return null;
    }

    /**
     * 查找指定扩展名的文件
     */
    private List<String> findFilesByExtension(File dir, String extension) {
        List<String> result = new ArrayList<>();
        try (Stream<Path> paths = Files.walk(dir.toPath(), 4)) {
            paths.filter(p -> p.toString().toLowerCase().endsWith("." + extension))
                    .forEach(p -> result.add(p.toString()));
        } catch (Exception e) {
            log.warn("扫描文件失败: {}", e.getMessage());
        }
        return result;
    }

    /**
     * 扫描目录结构（限制深度）
     */
    private List<String> scanDirectoryStructure(File dir, int maxDepth) {
        List<String> structure = new ArrayList<>();
        scanDirectory(dir, "", maxDepth, 0, structure);
        return structure;
    }

    private void scanDirectory(File dir, String prefix, int maxDepth, int currentDepth, List<String> result) {
        if (currentDepth > maxDepth) {
            return;
        }
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        // 排序：目录在前，文件在后
        Arrays.sort(files, (a, b) -> {
            if (a.isDirectory() != b.isDirectory()) {
                return a.isDirectory() ? -1 : 1;
            }
            return a.getName().compareTo(b.getName());
        });

        for (File file : files) {
            // 跳过隐藏目录和常见的非项目目录
            if (file.getName().startsWith(".") || "node_modules".equals(file.getName())
                    || "target".equals(file.getName()) || "dist".equals(file.getName())) {
                continue;
            }
            String indicator = file.isDirectory() ? "/" : "";
            result.add(prefix + file.getName() + indicator);
            if (file.isDirectory()) {
                scanDirectory(file, prefix + "  ", maxDepth, currentDepth + 1, result);
            }
        }
    }

    /**
     * 查找源代码目录
     */
    private File findSourceDir(File projectDir, String relativePath) {
        // 直接查找
        File direct = new File(projectDir, relativePath);
        if (direct.exists()) return direct;
        // 在 backend/frontend 子目录中查找
        File inBackend = new File(projectDir, "backend/" + relativePath);
        if (inBackend.exists()) return inBackend;
        File inFrontend = new File(projectDir, "frontend/" + relativePath);
        if (inFrontend.exists()) return inFrontend;
        return null;
    }

    /**
     * 从需求文本中提取关键词（中文分词简易版：按标点和空格切分，过滤短词）
     */
    private List<String> extractKeywords(String requirement) {
        String[] tokens = requirement.split("[，。、；：！？\\s,;:!?\\n]+");
        List<String> keywords = new ArrayList<>();
        for (String token : tokens) {
            String cleaned = token.trim();
            if (cleaned.length() >= 2 && cleaned.length() <= 20) {
                keywords.add(cleaned);
            }
        }
        // 限制关键词数量
        if (keywords.size() > 10) {
            keywords = keywords.subList(0, 10);
        }
        return keywords;
    }
}
