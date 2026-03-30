package com.codegenius.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Map;

/**
 * 命令白名单校验器
 * <p>
 * 硬编码允许执行的编译命令，禁止任何动态拼接，防止命令注入攻击。
 * </p>
 */
public final class CommandWhitelist {

    private static final Logger log = LoggerFactory.getLogger(CommandWhitelist.class);

    /**
     * 允许执行的后端编译命令
     */
    private static final List<String[]> BACKEND_COMMANDS = List.of(
            new String[]{"mvn", "clean", "compile", "-DskipTests"},
            new String[]{"mvn", "clean", "compile"}
    );

    /**
     * 允许执行的前端构建命令
     */
    private static final List<String[]> FRONTEND_COMMANDS = List.of(
            new String[]{"npm", "run", "build"},
            new String[]{"npm", "install"},
            new String[]{"npm", "install", "--production"}
    );

    /**
     * 所有白名单命令（按项目类型分组）
     */
    private static final Map<String, List<String[]>> WHITELIST = Map.of(
            "BACKEND", BACKEND_COMMANDS,
            "FRONTEND", FRONTEND_COMMANDS
    );

    private CommandWhitelist() {
        // 工具类禁止实例化
    }

    /**
     * 校验命令是否在白名单中
     *
     * @param projectType 项目类型（BACKEND / FRONTEND）
     * @param command     待校验命令数组
     * @return 是否合法
     */
    public static boolean validate(String projectType, String[] command) {
        if (command == null || command.length == 0) {
            log.warn("空命令被拒绝");
            return false;
        }

        List<String[]> allowedCommands = WHITELIST.get(projectType.toUpperCase());
        if (allowedCommands == null) {
            log.warn("未知项目类型: {}", projectType);
            return false;
        }

        for (String[] allowed : allowedCommands) {
            if (matches(allowed, command)) {
                return true;
            }
        }

        log.warn("命令不在白名单中: projectType={}, command={}", projectType, String.join(" ", command));
        return false;
    }

    /**
     * 获取指定项目类型的默认编译命令
     *
     * @param projectType 项目类型（BACKEND / FRONTEND）
     * @return 硬编码的编译命令数组
     */
    public static String[] getDefaultCompileCommand(String projectType) {
        return switch (projectType.toUpperCase()) {
            case "BACKEND" -> new String[]{"mvn", "clean", "compile", "-DskipTests"};
            case "FRONTEND" -> new String[]{"npm", "run", "build"};
            default -> throw new IllegalArgumentException("不支持的项目类型: " + projectType);
        };
    }

    private static boolean matches(String[] allowed, String[] actual) {
        if (allowed.length != actual.length) {
            return false;
        }
        for (int i = 0; i < allowed.length; i++) {
            if (!allowed[i].equals(actual[i])) {
                return false;
            }
        }
        return true;
    }
}
