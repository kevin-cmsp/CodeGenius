#!/bin/bash
# CodeGenius 环境检测脚本
# 检测 Docker、Maven、Node.js 是否可用

echo "=== CodeGenius 环境检测 ==="
echo ""

# 检测 Docker
echo "--- Docker 检测 ---"
if command -v docker &> /dev/null; then
    DOCKER_VERSION=$(docker --version 2>/dev/null)
    echo "[OK] Docker 已安装: $DOCKER_VERSION"
    
    if docker info &> /dev/null; then
        echo "[OK] Docker 守护进程运行正常"
        echo "  -> 编译模式: Docker 隔离编译（安全模式）"
    else
        echo "[WARN] Docker 守护进程未运行"
        echo "  -> 编译模式: 本地命令验证"
    fi
else
    echo "[INFO] Docker 未安装"
    echo "  -> 编译模式: 本地命令验证"
fi

echo ""

# 检测 Maven
echo "--- Maven 检测 ---"
if command -v mvn &> /dev/null; then
    MVN_VERSION=$(mvn --version 2>/dev/null | head -1)
    echo "[OK] Maven 已安装: $MVN_VERSION"
else
    echo "[WARN] Maven 未安装或未加入 PATH（要求 3.8+）"
fi

echo ""

# 检测 Node.js
echo "--- Node.js 检测 ---"
if command -v node &> /dev/null; then
    NODE_VERSION=$(node --version 2>/dev/null)
    echo "[OK] Node.js 已安装: $NODE_VERSION"
else
    echo "[WARN] Node.js 未安装或未加入 PATH（要求 18+）"
fi

echo ""

# 检测 npm
echo "--- npm 检测 ---"
if command -v npm &> /dev/null; then
    NPM_VERSION=$(npm --version 2>/dev/null)
    echo "[OK] npm 已安装: $NPM_VERSION"
else
    echo "[WARN] npm 未安装或未加入 PATH"
fi

echo ""

# 检测 Java
echo "--- Java 检测 ---"
if command -v java &> /dev/null; then
    JAVA_VERSION=$(java --version 2>/dev/null | head -1)
    echo "[OK] Java 已安装: $JAVA_VERSION"
else
    echo "[WARN] Java 未安装或未加入 PATH（要求 17+）"
fi

echo ""
echo "=== 检测完成 ==="
