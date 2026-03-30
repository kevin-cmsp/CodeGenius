package com.codegenius.agent;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParseResult;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.body.*;
import com.github.javaparser.ast.expr.AnnotationExpr;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * 源代码语义分析器
 * <p>
 * 使用 JavaParser 对 Java 源代码进行 AST 分析，
 * 使用正则对 TypeScript/Vue 源代码进行关键词扫描。
 * 提取类名、方法名、接口路径、依赖关系，构建代码知识图谱。
 * </p>
 */
@Component
public class SourceCodeAnalyzer {

    private static final Logger log = LoggerFactory.getLogger(SourceCodeAnalyzer.class);

    private final JavaParser javaParser = new JavaParser();

    /**
     * 分析 Java 源代码目录，提取 AST 信息
     *
     * @param sourceDir Java 源代码根目录
     * @return 代码知识图谱
     */
    public Map<String, Object> analyzeJavaSources(File sourceDir) {
        Map<String, Object> knowledge = new LinkedHashMap<>();
        List<Map<String, Object>> classes = new ArrayList<>();
        List<Map<String, Object>> controllers = new ArrayList<>();
        List<Map<String, Object>> services = new ArrayList<>();
        List<Map<String, Object>> entities = new ArrayList<>();

        try (Stream<Path> paths = Files.walk(sourceDir.toPath(), 20)) {
            paths.filter(p -> p.toString().endsWith(".java"))
                    .forEach(p -> {
                        try {
                            Map<String, Object> classInfo = analyzeJavaFile(p.toFile());
                            if (classInfo != null && !classInfo.isEmpty()) {
                                classes.add(classInfo);
                                // 分类
                                String stereotype = (String) classInfo.getOrDefault("stereotype", "");
                                switch (stereotype) {
                                    case "Controller", "RestController" -> controllers.add(classInfo);
                                    case "Service" -> services.add(classInfo);
                                    case "Entity" -> entities.add(classInfo);
                                }
                            }
                        } catch (Exception e) {
                            log.debug("解析 Java 文件失败: {}", p, e);
                        }
                    });
        } catch (IOException e) {
            log.error("扫描 Java 源文件目录失败: {}", sourceDir, e);
        }

        knowledge.put("totalClasses", classes.size());
        knowledge.put("classes", classes);
        knowledge.put("controllers", controllers);
        knowledge.put("services", services);
        knowledge.put("entities", entities);

        log.info("Java 源代码分析完成: {} 个类, {} 个控制器, {} 个服务, {} 个实体",
                classes.size(), controllers.size(), services.size(), entities.size());
        return knowledge;
    }

    /**
     * 分析单个 Java 文件的 AST
     */
    private Map<String, Object> analyzeJavaFile(File file) throws Exception {
        ParseResult<CompilationUnit> parseResult = javaParser.parse(file);
        if (!parseResult.isSuccessful() || parseResult.getResult().isEmpty()) {
            return null;
        }

        CompilationUnit cu = parseResult.getResult().get();
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("filePath", file.getAbsolutePath());
        info.put("package", cu.getPackageDeclaration().map(pd -> pd.getNameAsString()).orElse(""));

        // 提取所有类/接口声明
        List<TypeDeclaration<?>> types = cu.getTypes();
        if (types.isEmpty()) {
            return null;
        }

        TypeDeclaration<?> mainType = types.get(0);
        info.put("className", mainType.getNameAsString());
        info.put("isInterface", mainType instanceof ClassOrInterfaceDeclaration cid && cid.isInterface());

        // 提取注解 -> 确定 stereotype
        List<String> annotations = new ArrayList<>();
        String stereotype = "";
        for (AnnotationExpr ann : mainType.getAnnotations()) {
            String annName = ann.getNameAsString();
            annotations.add(annName);
            switch (annName) {
                case "RestController", "Controller" -> stereotype = "Controller";
                case "Service" -> stereotype = "Service";
                case "Repository", "Mapper" -> stereotype = "Repository";
                case "Entity", "Table" -> stereotype = "Entity";
                case "Component" -> { if (stereotype.isEmpty()) stereotype = "Component"; }
                case "Configuration" -> stereotype = "Configuration";
            }
        }
        info.put("annotations", annotations);
        info.put("stereotype", stereotype);

        // 提取字段
        List<Map<String, String>> fields = new ArrayList<>();
        for (FieldDeclaration field : mainType.getFields()) {
            for (VariableDeclarator var : field.getVariables()) {
                Map<String, String> fieldInfo = new LinkedHashMap<>();
                fieldInfo.put("name", var.getNameAsString());
                fieldInfo.put("type", var.getTypeAsString());
                fields.add(fieldInfo);
            }
        }
        info.put("fields", fields);

        // 提取方法
        List<Map<String, Object>> methods = new ArrayList<>();
        for (MethodDeclaration method : mainType.getMethods()) {
            Map<String, Object> methodInfo = new LinkedHashMap<>();
            methodInfo.put("name", method.getNameAsString());
            methodInfo.put("returnType", method.getTypeAsString());
            methodInfo.put("isPublic", method.isPublic());

            // 提取方法参数
            List<String> params = new ArrayList<>();
            method.getParameters().forEach(p -> params.add(p.getTypeAsString() + " " + p.getNameAsString()));
            methodInfo.put("parameters", params);

            // 提取方法上的注解 (REST 映射等)
            List<String> methodAnnotations = new ArrayList<>();
            for (AnnotationExpr ann : method.getAnnotations()) {
                methodAnnotations.add(ann.toString());
            }
            methodInfo.put("annotations", methodAnnotations);

            // 检测 REST 路径映射
            for (AnnotationExpr ann : method.getAnnotations()) {
                String annStr = ann.toString();
                if (annStr.contains("Mapping")) {
                    // 提取 HTTP 方法和路径
                    String httpMethod = extractHttpMethod(ann.getNameAsString());
                    String path = extractMappingPath(annStr);
                    if (httpMethod != null) {
                        methodInfo.put("httpMethod", httpMethod);
                        methodInfo.put("apiPath", path);
                    }
                }
            }

            methods.add(methodInfo);
        }
        info.put("methods", methods);

        // 提取 RequestMapping 类级别路径
        for (AnnotationExpr ann : mainType.getAnnotations()) {
            if (ann.getNameAsString().equals("RequestMapping")) {
                info.put("basePath", extractMappingPath(ann.toString()));
            }
        }

        // 提取继承/实现关系
        if (mainType instanceof ClassOrInterfaceDeclaration cid) {
            List<String> extendedTypes = new ArrayList<>();
            cid.getExtendedTypes().forEach(t -> extendedTypes.add(t.getNameAsString()));
            if (!extendedTypes.isEmpty()) {
                info.put("extends", extendedTypes);
            }

            List<String> implementedTypes = new ArrayList<>();
            cid.getImplementedTypes().forEach(t -> implementedTypes.add(t.getNameAsString()));
            if (!implementedTypes.isEmpty()) {
                info.put("implements", implementedTypes);
            }
        }

        return info;
    }

    /**
     * 从注解名称提取 HTTP 方法
     */
    private String extractHttpMethod(String annotationName) {
        return switch (annotationName) {
            case "GetMapping" -> "GET";
            case "PostMapping" -> "POST";
            case "PutMapping" -> "PUT";
            case "DeleteMapping" -> "DELETE";
            case "PatchMapping" -> "PATCH";
            case "RequestMapping" -> "REQUEST";
            default -> null;
        };
    }

    /**
     * 从映射注解中提取路径
     */
    private String extractMappingPath(String annotationStr) {
        // 匹配 @XxxMapping("/path") 或 @XxxMapping(value="/path")
        Matcher m = Pattern.compile("\"([^\"]+)\"").matcher(annotationStr);
        if (m.find()) {
            return m.group(1);
        }
        return "";
    }

    /**
     * 分析 TypeScript/Vue 前端源代码目录
     */
    public Map<String, Object> analyzeTypeScriptSources(File sourceDir) {
        Map<String, Object> knowledge = new LinkedHashMap<>();
        List<Map<String, Object>> components = new ArrayList<>();
        List<Map<String, Object>> stores = new ArrayList<>();
        List<Map<String, Object>> apiFiles = new ArrayList<>();
        List<Map<String, Object>> typeFiles = new ArrayList<>();

        try (Stream<Path> paths = Files.walk(sourceDir.toPath(), 20)) {
            paths.filter(p -> {
                        String name = p.toString().toLowerCase();
                        return name.endsWith(".vue") || name.endsWith(".ts") || name.endsWith(".tsx");
                    })
                    .filter(p -> !p.toString().contains("node_modules") && !p.toString().contains("dist"))
                    .forEach(p -> {
                        try {
                            Map<String, Object> fileInfo = analyzeTypeScriptFile(p.toFile());
                            if (fileInfo != null) {
                                String category = (String) fileInfo.getOrDefault("category", "");
                                switch (category) {
                                    case "component", "view" -> components.add(fileInfo);
                                    case "store" -> stores.add(fileInfo);
                                    case "api" -> apiFiles.add(fileInfo);
                                    case "type" -> typeFiles.add(fileInfo);
                                }
                            }
                        } catch (Exception e) {
                            log.debug("解析 TS/Vue 文件失败: {}", p, e);
                        }
                    });
        } catch (IOException e) {
            log.error("扫描前端源文件目录失败: {}", sourceDir, e);
        }

        knowledge.put("totalFiles", components.size() + stores.size() + apiFiles.size() + typeFiles.size());
        knowledge.put("components", components);
        knowledge.put("stores", stores);
        knowledge.put("apiFiles", apiFiles);
        knowledge.put("typeFiles", typeFiles);

        log.info("前端源代码分析完成: {} 个组件, {} 个Store, {} 个API, {} 个类型定义",
                components.size(), stores.size(), apiFiles.size(), typeFiles.size());
        return knowledge;
    }

    /**
     * 分析单个 TypeScript/Vue 文件
     */
    private Map<String, Object> analyzeTypeScriptFile(File file) throws IOException {
        String content = Files.readString(file.toPath());
        String fileName = file.getName().toLowerCase();

        Map<String, Object> info = new LinkedHashMap<>();
        info.put("filePath", file.getAbsolutePath());
        info.put("fileName", file.getName());

        // 确定文件类别
        String category;
        if (fileName.endsWith(".vue")) {
            category = file.getAbsolutePath().contains("views") ? "view" : "component";
        } else if (file.getAbsolutePath().contains("store")) {
            category = "store";
        } else if (file.getAbsolutePath().contains("api")) {
            category = "api";
        } else if (file.getAbsolutePath().contains("types")) {
            category = "type";
        } else {
            category = "util";
        }
        info.put("category", category);

        // 提取 export 的函数和类
        List<String> exports = new ArrayList<>();
        Matcher exportMatcher = Pattern.compile("export\\s+(?:default\\s+)?(?:function|class|const|interface|type|enum)\\s+(\\w+)")
                .matcher(content);
        while (exportMatcher.find()) {
            exports.add(exportMatcher.group(1));
        }
        info.put("exports", exports);

        // 提取 import 关系
        List<String> imports = new ArrayList<>();
        Matcher importMatcher = Pattern.compile("import\\s+.*?from\\s+['\"]([^'\"]+)['\"]").matcher(content);
        while (importMatcher.find()) {
            imports.add(importMatcher.group(1));
        }
        info.put("imports", imports);

        // 提取 Vue 组件中的 props 和 emits
        if (fileName.endsWith(".vue")) {
            Matcher propsMatcher = Pattern.compile("defineProps<\\{([^}]+)\\}>").matcher(content);
            if (propsMatcher.find()) {
                info.put("props", propsMatcher.group(1).trim());
            }
            Matcher emitsMatcher = Pattern.compile("defineEmits<\\{([^}]+)\\}>").matcher(content);
            if (emitsMatcher.find()) {
                info.put("emits", emitsMatcher.group(1).trim());
            }
        }

        // 提取 API 端点调用
        if ("api".equals(category)) {
            List<String> endpoints = new ArrayList<>();
            Matcher apiMatcher = Pattern.compile("\\.(get|post|put|delete|patch)\\(['\"]([^'\"]+)['\"]").matcher(content);
            while (apiMatcher.find()) {
                endpoints.add(apiMatcher.group(1).toUpperCase() + " " + apiMatcher.group(2));
            }
            info.put("endpoints", endpoints);
        }

        // 提取 interface 定义
        if ("type".equals(category)) {
            List<String> interfaces = new ArrayList<>();
            Matcher ifMatcher = Pattern.compile("export\\s+interface\\s+(\\w+)").matcher(content);
            while (ifMatcher.find()) {
                interfaces.add(ifMatcher.group(1));
            }
            info.put("interfaces", interfaces);
        }

        return info;
    }

    /**
     * 根据需求关键词匹配相关代码文件
     *
     * @param projectDir 项目目录
     * @param keywords   需求中的关键词
     * @return 匹配的文件路径及其内容
     */
    public Map<String, String> searchRelevantFiles(File projectDir, List<String> keywords) {
        Map<String, String> relevantFiles = new LinkedHashMap<>();

        try (Stream<Path> paths = Files.walk(projectDir.toPath(), 20)) {
            paths.filter(p -> {
                        String name = p.toString().toLowerCase();
                        return (name.endsWith(".java") || name.endsWith(".vue") || name.endsWith(".ts"))
                                && !name.contains("node_modules") && !name.contains("target") && !name.contains("dist");
                    })
                    .forEach(p -> {
                        try {
                            String fileName = p.getFileName().toString().toLowerCase();
                            String content = Files.readString(p);
                            String contentLower = content.toLowerCase();

                            for (String keyword : keywords) {
                                String kw = keyword.toLowerCase();
                                if (fileName.contains(kw) || contentLower.contains(kw)) {
                                    // 限制内容大小，只保留前 3000 字符
                                    String truncated = content.length() > 3000
                                            ? content.substring(0, 3000) + "\n... (文件已截断)"
                                            : content;
                                    relevantFiles.put(p.toString(), truncated);
                                    break;
                                }
                            }
                        } catch (IOException e) {
                            log.debug("读取文件失败: {}", p);
                        }
                    });
        } catch (IOException e) {
            log.error("搜索相关文件失败: {}", projectDir, e);
        }

        log.info("关键词搜索完成: 关键词={}, 匹配文件数={}", keywords, relevantFiles.size());
        return relevantFiles;
    }
}
