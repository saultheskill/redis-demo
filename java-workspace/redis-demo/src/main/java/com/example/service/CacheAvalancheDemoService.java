package com.example.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 缓存雪崩问题演示服务
 * 缓存雪崩：大量缓存同时过期，导致大量请求同时打到数据库
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CacheAvalancheDemoService {

    private final JedisPool jedisPool;
    private final DataSource dataSource;
    private final Random random = new Random();

    // 批量缓存key数量
    private static final int KEY_COUNT = 20;
    // 并发线程数
    private static final int THREAD_COUNT = 20;

    public void run() {
        ExecutorService executorService = Executors.newFixedThreadPool(THREAD_COUNT);

        try {
            log.info("========== 缓存雪崩问题演示 ==========\n");

            log.info("【场景1】模拟缓存雪崩：20个缓存同时过期，20个并发请求（无防护）");
            simulateCacheAvalancheWithoutProtection(executorService);

            log.info("\n【场景2】同样的场景（随机过期时间防护）");
            simulateCacheAvalancheWithRandomTTL(executorService);

            log.info("\n【场景3】同样的场景（多级缓存防护）");
            simulateCacheAvalancheWithMultiLevelCache(executorService);

            printSummary();
        } finally {
            executorService.shutdown();
        }
    }

    /**
     * 模拟缓存雪崩 - 无防护
     */
    private void simulateCacheAvalancheWithoutProtection(ExecutorService executorService) {
        // 准备：设置20个缓存，相同的TTL（同时过期）
        setupBatchCache(2);

        log.info("设置了20个缓存，TTL都是2秒，即将同时过期\n");
        sleep(2500);

        log.info("缓存已同时过期，20个并发请求到达！\n");

        AtomicInteger dbQueries = new AtomicInteger(0);
        AtomicInteger cacheHits = new AtomicInteger(0);
        CountDownLatch latch = new CountDownLatch(THREAD_COUNT);

        for (int i = 0; i < THREAD_COUNT; i++) {
            final int threadNum = i + 1;
            final String key = "product:" + (100 + (i % KEY_COUNT)); // 随机访问20个key

            executorService.submit(() -> {
                try {
                    log.info("  [线程{}] 查询 {}", threadNum, key);

                    try (Jedis jedis = jedisPool.getResource()) {
                        String cached = jedis.get(key);

                        if (cached != null) {
                            cacheHits.incrementAndGet();
                            log.info("  [线程{}] {} 缓存命中", threadNum, key);
                        } else {
                            // 缓存未命中，查数据库
                            dbQueries.incrementAndGet();
                            log.info("  [线程{}] {} 缓存未命中，查询数据库 ⚠️", threadNum, key);

                            String dbData = queryDatabase(key);
                            jedis.setex(key, 2, dbData); // 又设置相同的TTL
                        }
                    }
                } catch (Exception e) {
                    log.error("[线程{}] 出错", threadNum, e);
                } finally {
                    latch.countDown();
                }
            });
        }

        try {
            latch.await(15, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }

        log.warn("  ┌─────────────────────────────────────────────┐");
        log.warn("  │           缓存雪崩结果 (无防护)              │");
        log.warn("  ├─────────────────────────────────────────────┤");
        log.warn("  │  并发请求数:            20                   │");
        log.warn("  │  缓存命中:              {}                   │", cacheHits.get());
        log.warn("  │  数据库查询:            {} ❌                │", dbQueries.get());
        log.warn("  │  问题:                  大量请求打到数据库   │");
        log.warn("  └─────────────────────────────────────────────┘");
    }

    /**
     * 模拟缓存雪崩 - 随机过期时间防护
     */
    private void simulateCacheAvalancheWithRandomTTL(ExecutorService executorService) {
        // 清理并重新设置缓存，使用随机TTL
        setupBatchCacheWithRandomTTL();

        log.info("设置了20个缓存，TTL随机分布在2-4秒之间\n");
        sleep(2500);

        log.info("部分缓存开始过期，20个并发请求到达（随机TTL防护）\n");

        AtomicInteger dbQueries = new AtomicInteger(0);
        AtomicInteger cacheHits = new AtomicInteger(0);
        CountDownLatch latch = new CountDownLatch(THREAD_COUNT);

        for (int i = 0; i < THREAD_COUNT; i++) {
            final int threadNum = i + 1;
            final String key = "product:" + (100 + (i % KEY_COUNT));

            executorService.submit(() -> {
                try {
                    try (Jedis jedis = jedisPool.getResource()) {
                        String cached = jedis.get(key);

                        if (cached != null) {
                            cacheHits.incrementAndGet();
                            log.info("  [线程{}] {} 缓存命中", threadNum, key);
                        } else {
                            dbQueries.incrementAndGet();
                            log.info("  [线程{}] {} 缓存未命中，查询数据库", threadNum, key);

                            String dbData = queryDatabase(key);
                            // 使用随机过期时间，防止雪崩
                            int randomTtl = 60 + random.nextInt(60); // 60-120秒随机
                            jedis.setex(key, randomTtl, dbData);
                        }
                    }
                } catch (Exception e) {
                    log.error("[线程{}] 出错", threadNum, e);
                } finally {
                    latch.countDown();
                }
            });
        }

        try {
            latch.await(15, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }

        log.info("  ┌─────────────────────────────────────────────┐");
        log.info("  │           缓存雪崩结果 (随机TTL防护)         │");
        log.info("  ├─────────────────────────────────────────────┤");
        log.info("  │  并发请求数:            20                   │");
        log.info("  │  缓存命中:              {}                   │", cacheHits.get());
        log.info("  │  数据库查询:            {} ✓                 │", dbQueries.get());
        log.info("  │  效果:                  过期时间分散，压力分散│");
        log.info("  └─────────────────────────────────────────────┘");
    }

    /**
     * 模拟缓存雪崩 - 多级缓存防护
     */
    private void simulateCacheAvalancheWithMultiLevelCache(ExecutorService executorService) {
        // 清理缓存
        cleanBatchCache();

        log.info("模拟多级缓存架构：本地缓存(Caffeine) + Redis + 数据库\n");
        log.info("设置20个缓存到Redis，同时模拟本地缓存\n");

        // 设置Redis缓存
        setupBatchCacheWithRandomTTL();

        AtomicInteger localCacheHits = new AtomicInteger(0);
        AtomicInteger redisHits = new AtomicInteger(0);
        AtomicInteger dbQueries = new AtomicInteger(0);
        CountDownLatch latch = new CountDownLatch(THREAD_COUNT);

        for (int i = 0; i < THREAD_COUNT; i++) {
            final int threadNum = i + 1;
            final String key = "product:" + (100 + (i % KEY_COUNT));

            executorService.submit(() -> {
                try {
                    // 第1层：本地缓存（模拟）
                    // 模拟50%的本地缓存命中率
                    boolean localHit = random.nextInt(100) < 50;

                    if (localHit) {
                        localCacheHits.incrementAndGet();
                        log.info("  [线程{}] {} 本地缓存命中 ✓", threadNum, key);
                        return;
                    }

                    // 第2层：Redis缓存
                    try (Jedis jedis = jedisPool.getResource()) {
                        String cached = jedis.get(key);

                        if (cached != null) {
                            redisHits.incrementAndGet();
                            log.info("  [线程{}] {} Redis缓存命中", threadNum, key);
                            // 同时更新本地缓存（异步）
                        } else {
                            // 第3层：数据库
                            dbQueries.incrementAndGet();
                            log.info("  [线程{}] {} 缓存未命中，查询数据库", threadNum, key);

                            String dbData = queryDatabase(key);
                            jedis.setex(key, 60 + random.nextInt(60), dbData);
                        }
                    }
                } catch (Exception e) {
                    log.error("[线程{}] 出错", threadNum, e);
                } finally {
                    latch.countDown();
                }
            });
        }

        try {
            latch.await(15, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }

        log.info("  ┌─────────────────────────────────────────────┐");
        log.info("  │           缓存雪崩结果 (多级缓存防护)        │");
        log.info("  ├─────────────────────────────────────────────┤");
        log.info("  │  并发请求数:            20                   │");
        log.info("  │  本地缓存命中:          {}                   │", localCacheHits.get());
        log.info("  │  Redis缓存命中:         {}                   │", redisHits.get());
        log.info("  │  数据库查询:            {} ✓                 │", dbQueries.get());
        log.info("  │  效果:                  本地缓存分担大量请求 │");
        log.info("  └─────────────────────────────────────────────┘");
    }

    /**
     * 批量设置缓存（相同TTL）
     */
    private void setupBatchCache(int ttlSeconds) {
        try (Jedis jedis = jedisPool.getResource()) {
            for (int i = 0; i < KEY_COUNT; i++) {
                String key = "product:" + (100 + i);
                String value = String.format("ID:%d, Name:商品%d, Price:%d",
                        100 + i, i, 100 + random.nextInt(900));
                jedis.setex(key, ttlSeconds, value);
            }
            log.info("批量设置 {} 个缓存，TTL={}秒", KEY_COUNT, ttlSeconds);
        }
    }

    /**
     * 批量设置缓存（随机TTL）
     */
    private void setupBatchCacheWithRandomTTL() {
        cleanBatchCache();
        try (Jedis jedis = jedisPool.getResource()) {
            for (int i = 0; i < KEY_COUNT; i++) {
                String key = "product:" + (100 + i);
                String value = String.format("ID:%d, Name:商品%d, Price:%d",
                        100 + i, i, 100 + random.nextInt(900));
                int ttl = 2 + random.nextInt(2); // 2-3秒随机
                jedis.setex(key, ttl, value);
            }
            log.info("批量设置 {} 个缓存，TTL随机(2-3秒)", KEY_COUNT);
        }
    }

    /**
     * 清理批量缓存
     */
    private void cleanBatchCache() {
        try (Jedis jedis = jedisPool.getResource()) {
            for (int i = 0; i < KEY_COUNT; i++) {
                jedis.del("product:" + (100 + i));
            }
        }
    }

    private String queryDatabase(String key) {
        // 模拟数据库查询耗时
        sleep(100);

        try (Connection conn = dataSource.getConnection();
             Statement stmt = conn.createStatement()) {

            // 从key中提取ID
            String id = key.replace("product:", "");
            ResultSet rs = stmt.executeQuery("SELECT * FROM users WHERE id = " + id);

            if (rs.next()) {
                return String.format("ID:%d, Name:%s", rs.getInt("id"), rs.getString("name"));
            }

            return String.format("%s, 从数据库加载", key);
        } catch (SQLException e) {
            log.error("数据库查询失败", e);
            return key + ", 查询失败";
        }
    }

    private void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void printSummary() {
        log.info("\n========== 缓存雪崩防护方案总结 ==========");
        log.info("");
        log.info("缓存雪崩：大量缓存同时过期，导致大量请求同时打到数据库");
        log.info("");
        log.info("┌─────────────────┬────────────┬────────────┬─────────────────────────────┐");
        log.info("│     方案        │ 防护效果   │ 实现复杂度 │ 适用场景                    │");
        log.info("├─────────────────┼────────────┼────────────┼─────────────────────────────┤");
        log.info("│ 无防护          │    ❌      │    低      │ 不推荐                      │");
        log.info("│ 随机过期时间    │    ✅      │    低      │ 通用方案，推荐首选          │");
        log.info("│ 多级缓存        │    ✅✓     │    中      │ 高并发读场景                │");
        log.info("│ 缓存预热        │    ✅      │    中      │ 定时任务/启动时预热         │");
        log.info("│ 限流降级        │    ✅      │    高      │ 最后一道防线                │");
        log.info("└─────────────────┴────────────┴────────────┴─────────────────────────────┘");
        log.info("");
        log.info("推荐方案组合：");
        log.info("  1. 随机过期时间（基础防护）");
        log.info("  2. 多级缓存（本地+Redis）");
        log.info("  3. 缓存预热（避免冷启动）");
        log.info("  4. 限流降级（兜底保护）");
    }
}
