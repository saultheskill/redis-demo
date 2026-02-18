package com.example.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 缓存配置属性
 */
@Data
@Component
@ConfigurationProperties(prefix = "cache")
public class CacheProperties {
    /**
     * 正常数据过期时间（秒）
     */
    private int ttlNormal = 300;

    /**
     * 空值缓存过期时间（秒）
     */
    private int ttlNull = 60;

    /**
     * 缓存Key前缀
     */
    private String keyPrefix = "user:";
}
