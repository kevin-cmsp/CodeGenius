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
 * 前端工程师Agent
 * <p>
 * 根据架构方案调用百炼 qwen-coder 模型生成前端代码。
 * 输出：Vue 3 + TypeScript 源码，以文件路径->内容映射的形式存入 TaskContext。
 * 增强功能：
 * - 生成后自动检查 package.json 是否存在，缺失则补充默认配置
 * - 自动修复常见的依赖版本冲突（如 @vitejs/plugin-vue 与 vite 版本不匹配）
 * - 支持根据编译错误修复代码
 * </p>
 */
@Component
public class FrontendEngineerAgent {

    private static final Logger log = LoggerFactory.getLogger(FrontendEngineerAgent.class);

    private final BailianService bailianService;

    @Value("${bailei.model.coder:qwen-coder}")
    private String coderModel;

    /** 用于从模型输出中提取文件块的正则 */
    private static final Pattern FILE_BLOCK_PATTERN = Pattern.compile(
            "---\\s*FILE:\\s*(.+?)\\s*---\\s*\\n(.*?)\\n---\\s*END\\s*FILE\\s*---",
            Pattern.DOTALL
    );

    /** 默认的 package.json 内容（兜底方案） */
    private static final String DEFAULT_PACKAGE_JSON = """
            {
              "name": "frontend",
              "private": true,
              "version": "0.0.0",
              "type": "module",
              "scripts": {
                "dev": "vite",
                "build": "vue-tsc && vite build",
                "preview": "vite preview"
              },
              "dependencies": {
                "vue": "^3.4.0",
                "vue-router": "^4.2.0",
                "pinia": "^2.1.0",
                "axios": "^1.6.0",
                "element-plus": "^2.5.0"
              },
              "devDependencies": {
                "vite": "^5.0.0",
                "@vitejs/plugin-vue": "^5.0.0",
                "typescript": "^5.0.0",
                "vue-tsc": "^2.0.0"
              }
            }
            """;

    /** 默认的 vite.config.ts 内容（兜底方案） */
    private static final String DEFAULT_VITE_CONFIG = """
            import { defineConfig } from 'vite'
            import vue from '@vitejs/plugin-vue'
            
            export default defineConfig({
              plugins: [vue()],
              server: {
                proxy: {
                  '/api': {
                    target: 'http://localhost:8080',
                    changeOrigin: true
                  }
                }
              }
            })
            """;

    /** 默认的 tsconfig.json 内容（兜底方案） */
    private static final String DEFAULT_TSCONFIG = """
            {
              "compilerOptions": {
                "target": "ES2020",
                "useDefineForClassFields": true,
                "module": "ESNext",
                "lib": ["ES2020", "DOM", "DOM.Iterable"],
                "skipLibCheck": true,
                "moduleResolution": "bundler",
                "allowImportingTsExtensions": true,
                "resolveJsonModule": true,
                "isolatedModules": true,
                "noEmit": true,
                "jsx": "preserve",
                "strict": true,
                "noUnusedLocals": false,
                "noUnusedParameters": false,
                "noFallthroughCasesInSwitch": true,
                "baseUrl": ".",
                "paths": {
                  "@/*": ["src/*"]
                }
              },
              "include": ["src/**/*.ts", "src/**/*.d.ts", "src/**/*.tsx", "src/**/*.vue"],
              "references": [{ "path": "./tsconfig.node.json" }]
            }
            """;

    /** 默认的 tsconfig.node.json 内容（兜底方案） */
    private static final String DEFAULT_TSCONFIG_NODE = """
            {
              "compilerOptions": {
                "composite": true,
                "skipLibCheck": true,
                "module": "ESNext",
                "moduleResolution": "bundler",
                "allowSyntheticDefaultImports": true
              },
              "include": ["vite.config.ts"]
            }
            """;

    /** 默认的 index.html 内容（兜底方案） */
    private static final String DEFAULT_INDEX_HTML = """
            <!DOCTYPE html>
            <html lang="zh-CN">
              <head>
                <meta charset="UTF-8" />
                <link rel="icon" type="image/svg+xml" href="/vite.svg" />
                <meta name="viewport" content="width=device-width, initial-scale=1.0" />
                <title>应用</title>
              </head>
              <body>
                <div id="app"></div>
                <script type="module" src="/src/main.ts"></script>
              </body>
            </html>
            """;

    /** 默认的 env.d.ts 内容（兜底方案 - TypeScript 识别 .vue 文件所需） */
    private static final String DEFAULT_ENV_DTS = """
            /// <reference types="vite/client" />
            
            declare module '*.vue' {
              import type { DefineComponent } from 'vue'
              const component: DefineComponent<{}, {}, any>
              export default component
            }
            """;

    /** 默认的 main.ts 内容（兜底方案） */
    private static final String DEFAULT_MAIN_TS = """
            import { createApp } from 'vue'
            import ElementPlus from 'element-plus'
            import 'element-plus/dist/index.css'
            import App from './App.vue'
            import router from './router/index'
            import { createPinia } from 'pinia'
            
            const app = createApp(App)
            app.use(ElementPlus)
            app.use(createPinia())
            app.use(router)
            app.mount('#app')
            """;

    /** 默认的 router/index.ts 内容（兜底方案） */
    private static final String DEFAULT_ROUTER_INDEX = """
            import { createRouter, createWebHistory } from 'vue-router'
            import type { RouteRecordRaw } from 'vue-router'
            
            const routes: RouteRecordRaw[] = [
              {
                path: '/',
                name: 'Home',
                component: () => import('../views/HomeView.vue')
              }
            ]
            
            const router = createRouter({
              history: createWebHistory(),
              routes
            })
            
            export default router
            """;

    /** 默认的 HomeView.vue 内容（兜底方案 - 路由默认首页） */
    private static final String DEFAULT_HOME_VIEW = """
            <template>
              <div class="home">
                <h1>欢迎使用</h1>
              </div>
            </template>
            
            <script setup lang="ts">
            </script>
            
            <style scoped>
            .home {
              display: flex;
              justify-content: center;
              align-items: center;
              min-height: 100vh;
            }
            </style>
            """;

    /** 默认的 App.vue 内容（兜底方案） */
    private static final String DEFAULT_APP_VUE = """
            <template>
              <router-view />
            </template>
            
            <script setup lang="ts">
            </script>
            """;

    public FrontendEngineerAgent(BailianService bailianService) {
        this.bailianService = bailianService;
    }

    /**
     * 生成前端代码并存入上下文
     */
    public void generate(TaskContext context) {
        log.info("前端代码生成开始: taskId={}", context.getTaskId());

        String architecturePlan = context.getArchitecturePlan();
        if (architecturePlan == null || architecturePlan.isBlank()) {
            throw new IllegalStateException("架构方案为空，无法生成前端代码");
        }

        String systemPrompt = buildSystemPrompt();
        String userPrompt = buildUserPrompt(architecturePlan, context.getEnhancedRequirement());

        // 调用百炼 qwen-coder 模型生成前端代码
        String generatedCode = bailianService.callGeneration(coderModel, systemPrompt, userPrompt);

        // 解析模型输出，提取各文件内容
        Map<String, String> files = parseFileBlocks(generatedCode);

        if (files.isEmpty()) {
            log.warn("模型未返回标准文件格式，将整体内容作为代码存入");
            files.put("frontend/src/GeneratedCode.vue", generatedCode);
        }

        // 后处理：修正路径前缀，确保所有前端文件都在 frontend/ 目录下
        files = normalizeFrontendPaths(files);

        // 后处理：检查并补充缺失的核心配置文件
        ensureCoreFiles(files);

        // 后处理：修复 package.json 中的依赖版本冲突
        fixDependencyVersionConflicts(files);

        // 存入上下文
        for (Map.Entry<String, String> entry : files.entrySet()) {
            context.putGeneratedFile(entry.getKey(), entry.getValue());
        }

        log.info("前端代码生成完成: taskId={}, fileCount={}", context.getTaskId(), files.size());
    }

    /**
     * 根据编译错误修复前端代码
     *
     * @param context    任务上下文
     * @param errorInfo  编译错误信息
     */
    public void fixCode(TaskContext context, String errorInfo) {
        log.info("前端代码修复开始: taskId={}", context.getTaskId());

        String architecturePlan = context.getArchitecturePlan();
        String systemPrompt = buildFixSystemPrompt();
        String userPrompt = buildFixUserPrompt(architecturePlan, context.getEnhancedRequirement(), errorInfo, context.getGeneratedFiles());

        // 调用模型修复代码
        String fixedCode = bailianService.callGeneration(coderModel, systemPrompt, userPrompt);

        // 解析修复后的文件
        Map<String, String> fixedFiles = parseFileBlocks(fixedCode);

        if (!fixedFiles.isEmpty()) {
            // 后处理：修正路径前缀
            fixedFiles = normalizeFrontendPaths(fixedFiles);

            // 后处理：确保核心文件存在（检查 context 全量文件集，避免覆盖已生成的配置）
            Map<String, String> allFiles = new LinkedHashMap<>(context.getGeneratedFiles());
            allFiles.putAll(fixedFiles);
            ensureCoreFiles(allFiles);
            fixDependencyVersionConflicts(allFiles);
            // 只取新增的兜底文件（不在 fixedFiles 也不在 context 中的）
            for (Map.Entry<String, String> entry : allFiles.entrySet()) {
                if (!context.getGeneratedFiles().containsKey(entry.getKey()) && !fixedFiles.containsKey(entry.getKey())) {
                    fixedFiles.put(entry.getKey(), entry.getValue());
                }
            }

            // 更新修复的文件到上下文
            for (Map.Entry<String, String> entry : fixedFiles.entrySet()) {
                context.putGeneratedFile(entry.getKey(), entry.getValue());
            }
            log.info("前端代码修复完成: taskId={}, fixedFileCount={}", context.getTaskId(), fixedFiles.size());
        } else {
            log.warn("模型未返回修复后的文件: taskId={}", context.getTaskId());
        }
    }

    /**
     * 确保核心配置文件存在（package.json、vite.config.ts、tsconfig.json、tsconfig.node.json、index.html、env.d.ts）
     * 如果 AI 模型没有生成这些文件，使用默认模板补充
     */
    private void ensureCoreFiles(Map<String, String> files) {
        // 检查 package.json
        boolean hasPackageJson = files.keySet().stream()
                .anyMatch(path -> path.endsWith("package.json"));
        if (!hasPackageJson) {
            log.warn("AI 模型未生成 package.json，使用默认模板补充");
            files.put("frontend/package.json", DEFAULT_PACKAGE_JSON);
        }

        // 检查 vite.config.ts
        boolean hasViteConfig = files.keySet().stream()
                .anyMatch(path -> path.endsWith("vite.config.ts") || path.endsWith("vite.config.js"));
        if (!hasViteConfig) {
            log.warn("AI 模型未生成 vite.config.ts，使用默认模板补充");
            files.put("frontend/vite.config.ts", DEFAULT_VITE_CONFIG);
        }

        // 检查 tsconfig.json
        boolean hasTsConfig = files.keySet().stream()
                .anyMatch(path -> path.endsWith("tsconfig.json") && !path.endsWith("tsconfig.node.json"));
        if (!hasTsConfig) {
            log.warn("AI 模型未生成 tsconfig.json，使用默认模板补充");
            files.put("frontend/tsconfig.json", DEFAULT_TSCONFIG);
        }

        // 检查 tsconfig.node.json（tsconfig.json 中 references 引用了它，缺失会导致 TS6053 错误）
        boolean hasTsConfigNode = files.keySet().stream()
                .anyMatch(path -> path.endsWith("tsconfig.node.json"));
        if (!hasTsConfigNode) {
            log.warn("AI 模型未生成 tsconfig.node.json，使用默认模板补充");
            files.put("frontend/tsconfig.node.json", DEFAULT_TSCONFIG_NODE);
        }

        // 检查 index.html（Vite 入口文件，缺失会导致 "Could not resolve entry module index.html" 错误）
        boolean hasIndexHtml = files.keySet().stream()
                .anyMatch(path -> path.endsWith("index.html"));
        if (!hasIndexHtml) {
            log.warn("AI 模型未生成 index.html，使用默认模板补充");
            files.put("frontend/index.html", DEFAULT_INDEX_HTML);
        }

        // 检查 env.d.ts（TypeScript 识别 .vue 文件所需，缺失会导致 TS2307 无法识别 .vue 模块）
        boolean hasEnvDts = files.keySet().stream()
                .anyMatch(path -> path.endsWith("env.d.ts"));
        if (!hasEnvDts) {
            log.warn("AI 模型未生成 env.d.ts，使用默认模板补充");
            files.put("frontend/src/env.d.ts", DEFAULT_ENV_DTS);
        }

        // 检查 main.ts（Vue 应用入口文件，缺失会导致整个应用无法启动）
        boolean hasMainTs = files.keySet().stream()
                .anyMatch(path -> path.endsWith("src/main.ts") || path.endsWith("src/main.js"));
        if (!hasMainTs) {
            log.warn("AI 模型未生成 main.ts，使用默认模板补充");
            files.put("frontend/src/main.ts", DEFAULT_MAIN_TS);
        }

        // 检查 App.vue（Vue 根组件）
        boolean hasAppVue = files.keySet().stream()
                .anyMatch(path -> path.endsWith("src/App.vue"));
        if (!hasAppVue) {
            log.warn("AI 模型未生成 App.vue，使用默认模板补充");
            files.put("frontend/src/App.vue", DEFAULT_APP_VUE);
        }

        // 检查 router（路由配置文件 - 缺失会导致 TS2307: Cannot find module './router'）
        boolean hasRouter = files.keySet().stream()
                .anyMatch(path -> path.contains("router/index.ts") || path.contains("router/index.js")
                        || path.endsWith("src/router.ts") || path.endsWith("src/router.js"));
        if (!hasRouter) {
            log.warn("AI 模型未生成 router 配置文件，使用默认模板补充");
            files.put("frontend/src/router/index.ts", DEFAULT_ROUTER_INDEX);
        }

        // 检查 views/HomeView.vue（路由默认首页 - 路由引用了它，缺失会导致编译错误）
        boolean hasHomeView = files.keySet().stream()
                .anyMatch(path -> path.contains("views/") && path.endsWith(".vue"));
        if (!hasHomeView) {
            log.warn("AI 模型未生成任何视图组件，补充默认 HomeView.vue");
            files.put("frontend/src/views/HomeView.vue", DEFAULT_HOME_VIEW);
        }

        // 后处理：修正 main.ts 中 router 的 import 路径，确保与实际 router 文件位置一致
        fixMainTsRouterImport(files);
    }

    /**
     * 修正 main.ts 中 router 的 import 路径
     * <p>
     * AI 模型可能生成 import router from './router' 但实际文件在 ./router/index.ts，
     * 或者生成 import router from './router/index' 但实际文件在 ./router.ts。
     * 此方法确保 main.ts 中的 import 路径与实际 router 文件位置一致。
     * </p>
     */
    private void fixMainTsRouterImport(Map<String, String> files) {
        // 找到 main.ts 文件
        String mainTsKey = null;
        for (String key : files.keySet()) {
            if (key.endsWith("src/main.ts")) {
                mainTsKey = key;
                break;
            }
        }
        if (mainTsKey == null) {
            return;
        }

        // 判断 router 文件实际位置
        boolean hasRouterDir = files.keySet().stream()
                .anyMatch(path -> path.contains("router/index.ts") || path.contains("router/index.js"));
        boolean hasRouterFlat = files.keySet().stream()
                .anyMatch(path -> path.endsWith("src/router.ts") || path.endsWith("src/router.js"));

        String mainTsContent = files.get(mainTsKey);

        if (hasRouterDir) {
            // router 在 router/index.ts，确保 import 路径正确
            // 修正各种可能的 import 写法
            mainTsContent = mainTsContent
                    .replaceAll("from\\s+['\"]\\./router['\"]", "from './router/index'")
                    .replaceAll("import\\s+['\"]\\./router['\"]", "import './router/index'");
            // 但如果已经是 './router/index'，不需要修改
        } else if (hasRouterFlat) {
            // router 在 src/router.ts，确保 import 路径正确
            mainTsContent = mainTsContent
                    .replaceAll("from\\s+['\"]\\./router/index['\"]", "from './router'")
                    .replaceAll("import\\s+['\"]\\./router/index['\"]", "import './router'");
        }

        files.put(mainTsKey, mainTsContent);
    }

    /**
     * 修复 package.json 中常见的依赖版本冲突
     * 主要修复 @vitejs/plugin-vue 版本与 vite 版本不匹配的问题
     */
    private void fixDependencyVersionConflicts(Map<String, String> files) {
        for (Map.Entry<String, String> entry : files.entrySet()) {
            if (!entry.getKey().endsWith("package.json")) {
                continue;
            }

            String content = entry.getValue();
            boolean modified = false;

            // 修复 @vitejs/plugin-vue 版本不兼容
            // 如果使用了 vite 5.x，则 @vitejs/plugin-vue 必须是 5.x
            if (content.contains("\"vite\"") && content.contains("\"@vitejs/plugin-vue\"")) {
                // 检测是否使用了 vite 5
                if (content.contains("\"vite\": \"^5") || content.contains("\"vite\": \"~5") || content.contains("\"vite\": \"5")) {
                    // 修复 @vitejs/plugin-vue 不兼容版本
                    if (content.contains("\"@vitejs/plugin-vue\": \"^2") ||
                            content.contains("\"@vitejs/plugin-vue\": \"^3") ||
                            content.contains("\"@vitejs/plugin-vue\": \"^4") ||
                            content.contains("\"@vitejs/plugin-vue\": \"~2") ||
                            content.contains("\"@vitejs/plugin-vue\": \"~3") ||
                            content.contains("\"@vitejs/plugin-vue\": \"~4")) {
                        content = content.replaceAll(
                                "\"@vitejs/plugin-vue\":\\s*\"[^\"]+\"",
                                "\"@vitejs/plugin-vue\": \"^5.0.0\"");
                        modified = true;
                        log.info("自动修复 @vitejs/plugin-vue 版本为 ^5.0.0（兼容 Vite 5）");
                    }
                }
            }

            // 修复 vue-tsc 版本，确保存在
            if (!content.contains("vue-tsc") && content.contains("vue-tsc && vite build")) {
                // build script 中引用了 vue-tsc 但 devDependencies 中缺少
                content = content.replace(
                        "\"typescript\":",
                        "\"vue-tsc\": \"^2.0.0\",\n    \"typescript\":");
                modified = true;
                log.info("自动补充缺失的 vue-tsc 依赖");
            }

            if (modified) {
                entry.setValue(content);
            }
        }
    }

    /**
     * 从模型输出中解析文件块
     */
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

    /**
     * 去除 markdown 代码块标记
     */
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

    /**
     * 构建系统提示词
     */
    private String buildSystemPrompt() {
        return """
                你是一位资深前端工程师，精通 Vue 3 和 TypeScript。
                你的任务是根据架构方案生成完整、可编译的前端代码。
                
                【核心文件生成要求 - 必须生成】
                ⚠️ 重要：以下配置文件必须生成，否则项目无法编译！
                1. frontend/package.json（NPM 核心配置文件）- 必须放在项目根目录！
                2. frontend/vite.config.ts（Vite 配置文件）
                3. frontend/tsconfig.json（TypeScript 配置文件）
                4. frontend/tsconfig.node.json（Vite 配置的 TypeScript 支持 - tsconfig.json 引用了它！）
                5. frontend/index.html（Vite 入口 HTML 文件 - 缺失会导致 "Could not resolve entry module" 错误！）
                6. frontend/env.d.ts（TypeScript 声明文件 - 让 TS 识别 .vue 文件！）
                
                必须生成的完整文件清单（按优先级）：
                1. frontend/package.json - NPM 配置文件（绝对必须！）
                2. frontend/vite.config.ts - Vite 配置文件
                3. frontend/tsconfig.json - TypeScript 配置文件
                4. frontend/tsconfig.node.json - Vite 配置的 TS 支持
                5. frontend/index.html - Vite 入口 HTML（必须包含 <div id="app"> 和 <script type="module" src="/src/main.ts">）
                6. frontend/env.d.ts - Vue 模块声明文件
                7. frontend/src/main.ts - Vue 应用入口文件
                8. frontend/src/App.vue - Vue 根组件
                9. frontend/src/views/ 下的页面组件
                10. frontend/src/components/ 下的组件
                11. frontend/src/api/ 下的 API 调用
                12. frontend/src/store/ 下的 Pinia 状态管理
                13. frontend/src/router/ 下的路由配置
                14. frontend/src/types/ 下的 TypeScript 类型定义
                
                严格要求：
                1. Vue 3.4 + TypeScript 5 + Vite 5
                2. 使用 Composition API（<script setup lang="ts">）
                3. Element Plus 组件库
                4. Pinia 状态管理
                5. Vue Router 路由管理
                6. Axios 封装网络请求
                7. 响应式布局
                8. 所有注释使用中文
                
                【package.json 依赖版本 - 必须准确且兼容】
                ⚠️ 版本不兼容会导致 npm install 失败！
                必须使用以下版本：
                - vite: ^5.0.0（必须是 Vite 5）
                - @vitejs/plugin-vue: ^5.0.0（必须与 Vite 5 兼容，绝对不能用^2.3.0 或^4.x）
                - vue: ^3.4.0
                - vue-router: ^4.2.0
                - pinia: ^2.1.0
                - axios: ^1.6.0
                - element-plus: ^2.5.0
                - typescript: ^5.0.0
                - vue-tsc: ^2.0.0
                
                【版本兼容性警告 - 必读】
                ⚠️ 严重错误示例：
                - vite: ^5.0.0 + @vitejs/plugin-vue: ^2.3.0 → 版本不兼容，ERESOLVE 错误！
                - vite: ^5.0.0 + @vitejs/plugin-vue: ^4.0.0 → 版本不兼容！
                ✅ 正确搭配：
                - vite: ^5.0.0 + @vitejs/plugin-vue: ^5.0.0 → 版本兼容
                
                package.json 完整配置示例（必须严格遵守）：
                {
                  "name": "frontend",
                  "private": true,
                  "version": "0.0.0",
                  "type": "module",
                  "scripts": {
                    "dev": "vite",
                    "build": "vue-tsc && vite build",
                    "preview": "vite preview"
                  },
                  "dependencies": {
                    "vue": "^3.4.0",
                    "vue-router": "^4.2.0",
                    "pinia": "^2.1.0",
                    "axios": "^1.6.0",
                    "element-plus": "^2.5.0"
                  },
                  "devDependencies": {
                    "vite": "^5.0.0",
                    "@vitejs/plugin-vue": "^5.0.0",
                    "typescript": "^5.0.0",
                    "vue-tsc": "^2.0.0"
                  }
                }
                
                【输出格式 - 必须严格遵守】
                每个文件用以下格式标记：
                --- FILE: <相对路径> ---
                <文件内容>
                --- END FILE ---
                
                【路径示例】
                - frontend/package.json
                - frontend/vite.config.ts
                - frontend/tsconfig.json
                - frontend/tsconfig.node.json
                - frontend/index.html
                - frontend/env.d.ts
                - frontend/src/main.ts
                - frontend/src/App.vue
                - frontend/src/views/UserListView.vue
                - frontend/src/api/user.ts
                - frontend/src/router/index.ts
                - frontend/src/store/user.ts
                - frontend/src/types/index.ts
                
                【生成前自检清单】
                □ package.json 是否已生成？（最重要！）
                □ vite.config.ts 是否已生成？
                □ tsconfig.json 是否已生成？
                □ tsconfig.node.json 是否已生成？（tsconfig.json 引用了它！）
                □ index.html 是否已生成？（Vite 入口文件！）
                □ env.d.ts 是否已生成？（.vue 模块声明！）
                □ 依赖版本是否兼容（@vitejs/plugin-vue ^5.0.0 + vite ^5.0.0）？
                □ 所有文件路径是否以 frontend/ 开头？
                □ router 中引用的所有 views 组件文件是否都已生成？
                
                注意：只输出文件内容，不要输出额外的解释文字。
                """;
    }

    /**
     * 构建代码修复的系统提示词
     */
    private String buildFixSystemPrompt() {
        return """
                你是一位资深前端工程师，擅长修复编译错误。
                你的任务是根据编译错误信息，修复代码中的问题，生成可编译通过的代码。
                
                修复原则：
                1. 只修改有问题的文件，不要修改没有问题的文件
                2. 重点检查：import 路径错误、TypeScript 类型不匹配、缺少依赖
                3. 确保 package.json 中的依赖版本兼容（特别是 @vitejs/plugin-vue 必须与 vite 版本匹配）
                4. 如果是 ERESOLVE 错误，修复 package.json 中的版本冲突
                5. 如果缺少模块，在 package.json 中添加对应依赖
                6. 如果错误是 TS6053 找不到 tsconfig.node.json，必须生成该文件
                7. 如果错误是 "Could not resolve entry module index.html"，必须生成 frontend/index.html
                8. 如果 TS2307 找不到 .vue 模块，检查 env.d.ts 是否存在
                9. 如果 router 中引用的 views 组件不存在，必须补充生成这些 .vue 文件
                10. 修复不仅是修改有问题的文件，还要补充生成缺失的文件！
                
                【输出格式 - 必须严格遵守】
                只输出需要修复的文件，格式如下：
                --- FILE: <相对路径> ---
                <修复后的完整文件内容>
                --- END FILE ---
                
                注意：输出的是修复后的完整文件内容，不是补丁或 diff。
                """;
    }

    /**
     * 构建代码修复的用户提示词
     */
    private String buildFixUserPrompt(String architecturePlan, String enhancedRequirement,
                                       String errorInfo, Map<String, String> currentFiles) {
        StringBuilder sb = new StringBuilder();
        sb.append("=== 编译错误信息 ===\n");
        sb.append(errorInfo);
        sb.append("\n\n=== 架构方案 ===\n");
        sb.append(architecturePlan);
        sb.append("\n\n=== 当前有问题的代码文件 ===\n");

        // 只附加前端相关文件（限制总长度避免 token 超限）
        int fileCount = 0;
        for (Map.Entry<String, String> entry : currentFiles.entrySet()) {
            if (entry.getKey().startsWith("frontend/") && fileCount < 15) {
                sb.append("\n--- 文件: ").append(entry.getKey()).append(" ---\n");
                sb.append(entry.getValue());
                sb.append("\n--- END ---\n");
                fileCount++;
            }
        }

        sb.append("\n请根据编译错误修复以上代码，只输出需要修改的文件的完整内容。");
        return sb.toString();
    }

    /**
     * 构建用户提示词
     */
    private String buildUserPrompt(String architecturePlan, String enhancedRequirement) {
        return """
                === 架构方案 ===
                %s
                
                === 详细需求 ===
                %s
                
                请根据以上架构方案生成完整的前端 Vue 3 + TypeScript 代码。
                确保所有 API 调用与后端接口路径一致。
                """.formatted(architecturePlan, enhancedRequirement);
    }

    /**
     * 修正前端文件路径前缀
     * <p>
     * AI 模型有时不遵循路径约定，生成的文件路径缺少 frontend/ 前缀（如 src/main.ts、package.json），
     * 导致文件被直接写入工作空间根目录而不是 frontend/ 子目录。
     * 此方法确保所有前端文件路径都以 frontend/ 开头。
     * </p>
     */
    private Map<String, String> normalizeFrontendPaths(Map<String, String> files) {
        Map<String, String> normalized = new LinkedHashMap<>();

        for (Map.Entry<String, String> entry : files.entrySet()) {
            String path = entry.getKey().trim();
            // 统一使用正斜杠
            path = path.replace("\\", "/");

            // 如果路径已经以 frontend/ 开头，保持不变
            if (path.startsWith("frontend/")) {
                normalized.put(path, entry.getValue());
                continue;
            }

            // 如果路径明确属于后端（backend/ 开头），保持不变
            if (path.startsWith("backend/")) {
                normalized.put(path, entry.getValue());
                continue;
            }

            // 判断是否为前端文件
            boolean isFrontendFile = path.endsWith(".vue")
                    || path.endsWith(".ts")
                    || path.endsWith(".tsx")
                    || path.endsWith(".js")
                    || path.endsWith(".jsx")
                    || path.endsWith(".css")
                    || path.endsWith(".scss")
                    || path.endsWith(".less")
                    || path.equals("package.json")
                    || path.equals("tsconfig.json")
                    || path.equals("tsconfig.node.json")
                    || path.equals("vite.config.ts")
                    || path.equals("vite.config.js")
                    || path.equals("index.html")
                    || path.equals("env.d.ts")
                    || path.startsWith("src/")
                    || path.startsWith("public/");

            if (isFrontendFile) {
                String newPath = "frontend/" + path;
                log.info("修正前端文件路径前缀: {} -> {}", path, newPath);
                normalized.put(newPath, entry.getValue());
            } else {
                normalized.put(path, entry.getValue());
            }
        }

        return normalized;
    }
}
