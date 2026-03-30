package com.codegenius;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;

/**
 * CodeGenius 智能代码生成助手启动类
 */
@SpringBootApplication
@EnableAsync
public class CodeGeniusApplication {

    public static void main(String[] args) {
        SpringApplication.run(CodeGeniusApplication.class, args);
    }
}
