package com.example.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Redis 配置属性
 */
@Data
@Component
@ConfigurationProperties(prefix = "redis")
public class RedisProperties {
    private String host = "localhost";
    private int port = 6379;
    private String password;
    private int timeout = 2000;
    private Pool pool = new Pool();

    @Data
    public static class Pool {
        private int maxTotal = 10;
        private int maxIdle = 5;
        private int minIdle = 1;
    }
}
