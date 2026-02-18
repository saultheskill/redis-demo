package com.example;

import com.example.service.CachePenetrationDemoService;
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

    private final CachePenetrationDemoService demoService;

    public static void main(String[] args) {
        SpringApplication.run(RedisDemoApplication.class, args);
    }

    @Override
    public void run(String... args) {
        log.info("========== Spring Boot Redis MySQL 示例启动 ==========\n");

        // 运行缓存穿透演示
        demoService.run();

        log.info("\n========================================");
        log.info("所有测试完成！");

        // 演示完成后退出
        System.exit(0);
    }
}
