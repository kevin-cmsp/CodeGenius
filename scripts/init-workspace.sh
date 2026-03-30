#!/bin/bash
# CodeGenius 工作空间初始化脚本
# 用法: bash scripts/init-workspace.sh [workspace_path]

WORKSPACE_PATH="${1:-/projects/user-projects}"

echo "=== CodeGenius 工作空间初始化 ==="
echo "工作空间路径: $WORKSPACE_PATH"

# 创建工作空间目录
mkdir -p "$WORKSPACE_PATH"

# 创建上传临时目录
mkdir -p "$WORKSPACE_PATH/.uploads"

echo "工作空间初始化完成"
echo ""
echo "下一步："
echo "  1. 配置 backend/src/main/resources/application.yaml 中的 workspace.path"
echo "  2. 配置百炼 API Key (BAILEI_API_KEY 环境变量)"
echo "  3. 启动后端: cd backend && mvn spring-boot:run"
echo "  4. 启动前端: cd frontend && npm install && npm run dev"
