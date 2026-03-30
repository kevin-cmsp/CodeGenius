# 安全实践指南 v1.0

## 编译验证双模式安全

### Docker 模式
- 容器挂载目录严格限定在 workspace.path 子目录
- 资源限制：CPU 1核 / 内存 2GB
- 禁用 privileged 模式，禁止挂载敏感目录
- 使用 `--security-opt=no-new-privileges` 禁止提权
- 容器使用 `--rm` 自动清理，不保留运行痕迹

### 本地模式（无 Docker）
- **命令白名单**：仅允许硬编码的 mvn/npm 命令，禁止任何动态拼接
  - 后端：`mvn clean compile -DskipTests`
  - 前端：`npm run build`
- **路径二次校验**：编译前再次校验工作目录是否在 workspace.path 内
  - 使用 `PathValidator.isWithinWorkspace()` 进行规范化路径比较
  - 防止符号链接和路径穿越攻击
- **超时熔断**：后端 300s / 前端 180s，超时强制终止进程
  - 使用 `Process.destroyForcibly()` 确保进程完全终止
- **进程隔离**：使用 ProcessBuilder 隔离执行，捕获标准错误流

## 文件操作安全
- 所有文件写入操作经过 `PathValidator` 校验
- 文件名安全校验（禁止特殊字符、路径穿越字符）
- 文件上传格式白名单：TXT/MD/DOCX/JPG/JPEG/PNG/BMP/WEBP
- 自动排除 GIF 格式
- 图片大小限制 5MB

## 构建文件安全扫描
- 扫描 `pom.xml`：检测危险插件（exec-maven-plugin、maven-antrun-plugin 等）
- 扫描 `package.json`：检测危险脚本命令（rm -rf、curl|sh 等）
- 检测 preinstall/postinstall 钩子脚本
- 发现风险时拒绝执行并提示人工审核

## 环境检测安全
- Docker 检测仅执行 `docker --version` 和 `docker info`，无副作用
- 本地模式不尝试安装/修改用户环境
- 检测结果缓存在应用上下文中，避免重复执行

## API 安全
- 文件上传大小限制（单文件 20MB，总请求 50MB）
- CORS 配置（生产环境需限定具体域名）
- 输入参数校验（非空、格式检查）

## 审计建议
- 检查 `logs/compile-audit.log`：记录编译模式、耗时、结果
- 无 Docker 环境建议定期检查 Maven/Node.js 版本合规性
- 定期审查 CommandWhitelist 中的命令列表
- 监控异常路径校验失败日志（可能的攻击尝试）

## 安全配置清单
| 项目 | 配置位置 | 说明 |
|------|----------|------|
| 编译超时 | application.yaml | backend: 300s, frontend: 180s |
| 工作空间 | application.yaml | workspace.path 限定目录 |
| 上传限制 | application.yaml | 单文件 20MB / 总请求 50MB |
| 命令白名单 | CommandWhitelist.java | 硬编码，不可配置 |
| 路径校验 | PathValidator.java | 规范化路径比较 |
| Docker 资源 | DockerCompiler.java | CPU 1核 / 内存 2GB |
