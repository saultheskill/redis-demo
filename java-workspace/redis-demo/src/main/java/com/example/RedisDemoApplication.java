package com.example;

import com.example.menu.MenuService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

/**
 * Spring Boot 主应用
 */
@Slf4j
@SpringBootApplication
@EnableConfigurationProperties
@RequiredArgsConstructor
public class RedisDemoApplication implements CommandLineRunner {

    private final MenuService menuService;

    public static void main(String[] args) {
        SpringApplication.run(RedisDemoApplication.class, args);
    }

    @Override
    public void run(String... args) {
        log.info("========== Spring Boot Redis MySQL 示例启动 ==========\n");

        // 显示交互式菜单
        menuService.showMenu();

        log.info("\n========================================");
        log.info("程序已退出");

        // 退出应用
        System.exit(0);
    }
}
