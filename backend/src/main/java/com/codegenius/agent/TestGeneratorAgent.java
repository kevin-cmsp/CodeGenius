package com.codegenius.agent;

import com.codegenius.model.TaskContext;
import com.codegenius.service.BailianService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 测试代码生成Agent
 * <p>
 * 根据已生成的后端/前端代码，调用百炼 qwen-coder 模型生成对应的单元测试。
 * - 后端：JUnit 5 + Mockito 测试
 * - 前端：Jest + Vue Test Utils 测试
 * </p>
 */
@Component
public class TestGeneratorAgent {

    private static final Logger log = LoggerFactory.getLogger(TestGeneratorAgent.class);

    private final BailianService bailianService;

    @Value("${bailei.model.coder:qwen-coder}")
    private String coderModel;

    private static final Pattern FILE_BLOCK_PATTERN = Pattern.compile(
            "---\\s*FILE:\\s*(.+?)\\s*---\\s*\\n(.*?)\\n---\\s*END\\s*FILE\\s*---",
            Pattern.DOTALL
    );

    public TestGeneratorAgent(BailianService bailianService) {
        this.bailianService = bailianService;
    }

    /**
     * 为已生成的代码生成单元测试
     */
    public void generateTests(TaskContext context) {
        log.info("测试代码生成开始: taskId={}", context.getTaskId());

        Map<String, String> generatedFiles = context.getGeneratedFiles();
        if (generatedFiles == null || generatedFiles.isEmpty()) {
            log.warn("没有已生成的代码文件，跳过测试生成");
            return;
        }

        // 收集需要生成测试的源文件（Controller / Service）
        StringBuilder backendSources = new StringBuilder();
        StringBuilder frontendSources = new StringBuilder();

        for (Map.Entry<String, String> entry : generatedFiles.entrySet()) {
            String path = entry.getKey();
            String content = entry.getValue();
            if (path.endsWith("Controller.java") || path.endsWith("Service.java") || path.endsWith("ServiceImpl.java")) {
                backendSources.append("--- FILE: ").append(path).append(" ---\n")
                        .append(content.length() > 2000 ? content.substring(0, 2000) + "\n..." : content)
                        .append("\n--- END FILE ---\n\n");
            } else if (path.endsWith(".vue") || (path.endsWith(".ts") && path.contains("store"))) {
                frontendSources.append("--- FILE: ").append(path).append(" ---\n")
                        .append(content.length() > 2000 ? content.substring(0, 2000) + "\n..." : content)
                        .append("\n--- END FILE ---\n\n");
            }
        }

        // 生成后端测试
        if (!backendSources.isEmpty()) {
            generateBackendTests(context, backendSources.toString());
        }

        // 生成前端测试
        if (!frontendSources.isEmpty()) {
            generateFrontendTests(context, frontendSources.toString());
        }

        log.info("测试代码生成完成: taskId={}", context.getTaskId());
    }

    private void generateBackendTests(TaskContext context, String sources) {
        String systemPrompt = """
                你是一位资深 Java 测试工程师，精通 JUnit 5 和 Mockito。
                根据提供的源代码文件，为每个 Controller 和 Service 类生成对应的单元测试。
                
                要求：
                1. 使用 JUnit 5 (@Test, @DisplayName, @BeforeEach 等)
                2. 使用 Mockito 模拟依赖 (@Mock, @InjectMocks, @ExtendWith(MockitoExtension.class))
                3. 每个公共方法至少一个测试用例
                4. 包含正常流程和异常流程测试
                5. 使用 AssertJ 断言风格
                6. Controller 测试使用 MockMvc
                
                输出格式：
                --- FILE: <测试文件路径> ---
                <文件内容>
                --- END FILE ---
                
                路径示例：backend/src/test/java/com/example/controller/UserControllerTest.java
                """;

        String userPrompt = "请为以下源代码生成单元测试：\n\n" + sources;

        String result = bailianService.callGeneration(coderModel, systemPrompt, userPrompt);
        Map<String, String> testFiles = parseFileBlocks(result);

        for (Map.Entry<String, String> entry : testFiles.entrySet()) {
            context.putGeneratedFile(entry.getKey(), entry.getValue());
        }

        log.info("后端测试代码生成: {} 个文件", testFiles.size());
    }

    private void generateFrontendTests(TaskContext context, String sources) {
        String systemPrompt = """
                你是一位资深前端测试工程师，精通 Vitest 和 Vue Test Utils。
                根据提供的 Vue/TypeScript 源代码，生成对应的单元测试。
                
                要求：
                1. 使用 Vitest 测试框架 (describe, it, expect)
                2. Vue 组件测试使用 @vue/test-utils 的 mount/shallowMount
                3. Pinia Store 测试使用 createTestingPinia
                4. 每个组件至少测试渲染和关键交互
                5. API 调用使用 vi.mock 模拟
                
                输出格式：
                --- FILE: <测试文件路径> ---
                <文件内容>
                --- END FILE ---
                
                路径示例：frontend/src/__tests__/UserList.spec.ts
                """;

        String userPrompt = "请为以下前端代码生成单元测试：\n\n" + sources;

        String result = bailianService.callGeneration(coderModel, systemPrompt, userPrompt);
        Map<String, String> testFiles = parseFileBlocks(result);

        for (Map.Entry<String, String> entry : testFiles.entrySet()) {
            context.putGeneratedFile(entry.getKey(), entry.getValue());
        }

        log.info("前端测试代码生成: {} 个文件", testFiles.size());
    }

    private Map<String, String> parseFileBlocks(String modelOutput) {
        Map<String, String> files = new LinkedHashMap<>();
        Matcher matcher = FILE_BLOCK_PATTERN.matcher(modelOutput);
        while (matcher.find()) {
            String filePath = matcher.group(1).trim();
            String fileContent = matcher.group(2).trim();
            fileContent = stripCodeFence(fileContent);
            files.put(filePath, fileContent);
        }
        return files;
    }

    private String stripCodeFence(String content) {
        String trimmed = content.trim();
        if (trimmed.startsWith("```")) {
            int firstNewline = trimmed.indexOf('\n');
            if (firstNewline > 0) {
                trimmed = trimmed.substring(firstNewline + 1);
            }
        }
        if (trimmed.endsWith("```")) {
            trimmed = trimmed.substring(0, trimmed.length() - 3).trim();
        }
        return trimmed;
    }
}
