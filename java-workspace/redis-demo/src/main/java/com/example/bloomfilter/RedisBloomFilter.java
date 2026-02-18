package com.example.bloomfilter;

import com.example.config.BloomFilterProperties;
import com.example.config.CacheProperties;
import com.google.common.hash.BloomFilter;
import com.google.common.hash.Funnels;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;

import javax.annotation.PostConstruct;
import javax.sql.DataSource;
import java.nio.charset.Charset;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * Redis + 布隆过滤器
 * 用于防止缓存穿透攻击
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RedisBloomFilter {

    private final JedisPool jedisPool;
    private final DataSource dataSource;
    private final BloomFilterProperties bloomFilterProperties;
    private final CacheProperties cacheProperties;

    private BloomFilter<String> bloomFilter;

    @PostConstruct
    public void init() {
        // 初始化布隆过滤器
        this.bloomFilter = BloomFilter.create(
                Funnels.stringFunnel(Charset.defaultCharset()),
                bloomFilterProperties.getExpectedInsertions(),
                bloomFilterProperties.getFalsePositiveProbability()
        );
        log.info("布隆过滤器初始化完成，预计容量: {}, 误判率: {}%",
                bloomFilterProperties.getExpectedInsertions(),
                bloomFilterProperties.getFalsePositiveProbability() * 100);

        // 从数据库加载用户ID
        loadAllUserIds();
    }

    /**
     * 从数据库加载所有用户ID到布隆过滤器
     */
    public void loadAllUserIds() {
        log.info("正在从数据库加载用户ID到布隆过滤器...");
        int count = 0;
        try (Connection conn = dataSource.getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT id FROM users")) {
            while (rs.next()) {
                String userId = String.valueOf(rs.getInt("id"));
                bloomFilter.put(userId);
                count++;
            }
            log.info("已加载 {} 个用户ID到布隆过滤器", count);
        } catch (SQLException e) {
            log.error("加载用户ID失败", e);
        }
    }

    /**
     * 判断用户ID是否可能存在
     *
     * @return true: 可能存在（需要查缓存/数据库）; false: 肯定不存在
     */
    public boolean mightContain(String userId) {
        return bloomFilter.mightContain(userId);
    }

    /**
     * 添加用户ID到布隆过滤器（新用户注册时使用）
     */
    public void put(String userId) {
        bloomFilter.put(userId);
        log.debug("用户ID {} 已添加到布隆过滤器", userId);
    }

    /**
     * 查询用户信息（带布隆过滤器防护）
     */
    public String getUserWithBloomFilter(String userId) {
        log.info("[布隆过滤器] 查询用户ID={}", userId);

        // 第1层：布隆过滤器判断
        if (!mightContain(userId)) {
            log.info("  [布隆过滤器拦截] ID={} 肯定不存在，直接返回", userId);
            return null;
        }
        log.info("  [布隆过滤器放行] ID={} 可能存在", userId);

        // 第2层：查Redis缓存
        try (Jedis jedis = jedisPool.getResource()) {
            String cacheKey = cacheProperties.getKeyPrefix() + userId;
            String cached = jedis.get(cacheKey);

            if (cached != null) {
                if ("null".equals(cached)) {
                    log.info("  [Redis缓存命中] 空值缓存，用户不存在");
                    return null;
                }
                log.info("  [Redis缓存命中] 用户数据: {}", cached);
                return cached;
            }
            log.info("  [Redis缓存未命中] 准备查询数据库");

            // 第3层：查数据库
            String userData = queryDatabase(userId);

            // 写入缓存（包括空值）
            if (userData != null) {
                jedis.setex(cacheKey, cacheProperties.getTtlNormal(), userData);
                log.info("  [写入Redis缓存] 用户数据，过期{}秒", cacheProperties.getTtlNormal());
            } else {
                jedis.setex(cacheKey, cacheProperties.getTtlNull(), "null");
                log.info("  [写入Redis缓存] 空值，过期{}秒", cacheProperties.getTtlNull());
            }

            return userData;
        }
    }

    private String queryDatabase(String userId) {
        String sql = "SELECT * FROM users WHERE id = " + userId;
        log.info("  [查询数据库] SQL: {}", sql);
        try (Connection conn = dataSource.getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            if (rs.next()) {
                String result = String.format("ID:%d, Name:%s, Email:%s",
                        rs.getInt("id"),
                        rs.getString("name"),
                        rs.getString("email"));
                log.info("  [数据库返回] 用户存在: {}", result);
                return result;
            } else {
                log.info("  [数据库返回] 用户不存在");
                return null;
            }
        } catch (SQLException e) {
            log.error("查询数据库失败", e);
            return null;
        }
    }
}
