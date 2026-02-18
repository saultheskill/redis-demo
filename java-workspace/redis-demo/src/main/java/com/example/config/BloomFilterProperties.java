package com.example.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 布隆过滤器配置属性
 */
@Data
@Component
@ConfigurationProperties(prefix = "bloom-filter")
public class BloomFilterProperties {
    /**
     * 预计插入元素数量
     */
    private long expectedInsertions = 10000;

    /**
     * 误判率 (0.01 = 1%)
     */
    private double falsePositiveProbability = 0.01;
}
