package com.example.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;
import redis.clients.jedis.params.SetParams;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 缓存击穿问题演示服务
 * 缓存击穿：热点key突然过期，大量并发请求同时打到数据库
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CacheBreakdownDemoService {

    private final JedisPool jedisPool;
    private final DataSource dataSource;

    // 线程池模拟并发（每次run时初始化）
    private ExecutorService executorService;

    public void run() {
        // 每次运行创建新线程池，避免重复使用已关闭的线程池
        this.executorService = Executors.newFixedThreadPool(10);

        try {
            log.info("========== 缓存击穿问题演示 ==========\n");

            // 准备数据：设置一个热点key
            setupHotData();

            log.info("【场景1】模拟缓存击穿：热点key过期，10个并发请求同时到达（无防护）");
            simulateCacheBreakdownWithoutProtection();

            log.info("\n【场景2】同样的场景（互斥锁防护）");
            simulateCacheBreakdownWithLock();

            log.info("\n【场景3】同样的场景（逻辑过期防护）");
            simulateCacheBreakdownWithLogicalExpire();

            printSummary();
        } finally {
            // 确保线程池被关闭
            if (executorService != null && !executorService.isShutdown()) {
                executorService.shutdown();
            }
        }
    }

    /**
     * 准备热点数据
     */
    private void setupHotData() {
        try (Jedis jedis = jedisPool.getResource()) {
            // 设置热点数据，初始TTL 2秒
            jedis.setex("product:100", 2, "ID:100, Name:热门商品, Price:999, Stock:100");
            log.info("准备热点数据: product:100，TTL=2秒\n");
        }
    }

    /**
     * 模拟缓存击穿 - 无防护
     */
    private void simulateCacheBreakdownWithoutProtection() {
        AtomicInteger dbQueries = new AtomicInteger(0);
        CountDownLatch latch = new CountDownLatch(10);

        log.info("等待缓存过期...");
        sleep(2500); // 等待key过期

        log.info("缓存已过期，10个并发请求同时到达！\n");

        for (int i = 0; i < 10; i++) {
            final int threadNum = i + 1;
            executorService.submit(() -> {
                try {
                    log.info("  [线程{}] 开始查询", threadNum);

                    try (Jedis jedis = jedisPool.getResource()) {
                        String cached = jedis.get("product:100");

                        if (cached == null) {
                            log.info("  [线程{}] 缓存未命中，准备查询数据库 ⚠️", threadNum);

                            // 查询数据库
                            dbQueries.incrementAndGet();
                            String dbData = queryDatabase();

                            // 重建缓存
                            jedis.setex("product:100", 60, dbData);
                            log.info("  [线程{}] 数据库查询完成，缓存已重建", threadNum);
                        } else {
                            log.info("  [线程{}] 缓存命中: {}", threadNum, cached);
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
            latch.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }

        log.warn("  ┌─────────────────────────────────────────────┐");
        log.warn("  │           缓存击穿结果 (无防护)              │");
        log.warn("  ├─────────────────────────────────────────────┤");
        log.warn("  │  并发请求数:            10                   │");
        log.warn("  │  数据库查询次数:        {} ❌                │", dbQueries.get());
        log.warn("  │  问题:                  所有请求都打到数据库  │");
        log.warn("  └─────────────────────────────────────────────┘");
    }

    /**
     * 模拟缓存击穿 - 互斥锁防护演示
     *
     * 场景设置：
     * 1. 先删除缓存 key，模拟缓存失效的场景
     * 2. 启动10个并发线程同时查询同一 key
     * 3. 使用互斥锁确保只有1个线程查数据库，其他线程等待
     *
     * 预期结果：
     * - 数据库查询次数 = 1 (理想情况)
     * - 其他9个线程通过重试命中缓存
     */
    private void simulateCacheBreakdownWithLock() {
        // 数据库查询计数器，用于统计实际查询次数
        AtomicInteger dbQueries = new AtomicInteger(0);
        // CountDownLatch用于等待所有10个线程完成
        CountDownLatch latch = new CountDownLatch(10);

        // ========== 准备阶段：清理缓存 ==========
        // 主动删除缓存，模拟缓存失效(如TTL过期或手动清除)
        try (Jedis jedis = jedisPool.getResource()) {
            jedis.del("product:100");
        }

        log.info("缓存已清理，10个并发请求同时到达（使用互斥锁）\n");

        // ========== 并发测试：启动10个线程 ==========
        for (int i = 0; i < 10; i++) {
            final int threadNum = i + 1;  // 线程编号1-10
            executorService.submit(() -> {
                try {
                    log.info("  [线程{}] 开始查询", threadNum);

                    // 调用互斥锁保护的查询方法
                    // 内部逻辑：
                    // - 第一个获取锁的线程：查缓存(未命中) → 获取锁 → 查数据库 → 重建缓存 → 释放锁
                    // - 其他9个线程：查缓存(未命中) → 获取锁失败 → 等待100ms → 重试 → 命中缓存
                    String result = getWithMutexLock("product:100", dbQueries, threadNum);
                    log.info("  [线程{}] 获取结果: {}", threadNum,
                            result.length() > 30 ? result.substring(0, 30) + "..." : result);
                } catch (Exception e) {
                    log.error("[线程{}] 出错", threadNum, e);
                } finally {
                    // 线程完成，计数器-1
                    latch.countDown();
                }
            });
        }

        // ========== 等待所有线程完成 ==========
        try {
            // 最多等待10秒，防止死等
            latch.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }

        // ========== 输出结果统计 ==========
        log.info("  ┌─────────────────────────────────────────────┐");
        log.info("  │           缓存击穿结果 (互斥锁防护)          │");
        log.info("  ├─────────────────────────────────────────────┤");
        log.info("  │  并发请求数:            10                   │");
        log.info("  │  数据库查询次数:        {} ✓                 │", dbQueries.get());
        log.info("  │  效果:                  只有一个线程查数据库  │");
        log.info("  └─────────────────────────────────────────────┘");
    }

    /**
     * 互斥锁实现 - 解决缓存击穿问题
     *
     * 核心思想：当缓存失效时，只允许一个线程去查询数据库并重建缓存，
     *         其他线程等待获取锁，避免大量并发请求同时打到数据库
     *
     * @param key          缓存key (如 "product:100")
     * @param dbQueries    数据库查询计数器(用于统计实际查询次数)
     * @param threadNum    线程编号(用于日志追踪)
     * @return             查询结果(从缓存或数据库获取)
     */
    private String getWithMutexLock(String key, AtomicInteger dbQueries, int threadNum) {
        // 从连接池获取Jedis连接，try-with-resources自动关闭
        try (Jedis jedis = jedisPool.getResource()) {

            // ========== 第1步：先查缓存 ==========
            // 尝试从Redis获取缓存数据
            String cached = jedis.get(key);
            if (cached != null) {
                // 缓存命中，直接返回数据
                // 这是最常见的情况，也是性能最好的路径
                return cached;
            }

            // 缓存未命中，说明可能发生了缓存击穿
            // 需要获取互斥锁，防止多个线程同时查询数据库

            // ========== 第2步：尝试获取互斥锁 ==========
            // 锁的key格式: lock:product:100 (与数据key关联但不同)
            String lockKey = "lock:" + key;
            // tryLock使用Redis的setnx命令，10秒过期时间防止死锁
            boolean locked = tryLock(jedis, lockKey, 10);

            if (!locked) {
                // 获取锁失败，说明其他线程正在查询数据库并重建缓存
                // 当前线程需要等待一段时间后重试
                log.info("    [线程{}][互斥锁] 获取锁失败，等待后重试...", threadNum);
                sleep(100);  // 休眠100ms，给重建线程留出时间
                // 递归调用自己，重新走"查缓存"流程
                // 此时其他线程可能已完成缓存重建，下次就能命中缓存
                return getWithMutexLock(key, dbQueries, threadNum);
            }

            // ========== 获取锁成功 ==========
            // 当前线程成为"重建线程"，负责查询数据库并重建缓存
            // 注意：此时其他9个线程都在等待锁或重试中

            try {
                // ========== 第3步：双重检查(Double Check) ==========
                // 为什么要再查一次缓存？
                // 场景：线程A获取锁期间，线程B获取锁失败等待100ms后重试
                //       如果线程A已完成缓存重建，线程B重试时直接命中缓存即可
                //       避免线程B再去竞争锁和查数据库
                cached = jedis.get(key);
                if (cached != null) {
                    // 缓存已被其他线程重建，直接返回
                    return cached;
                }

                // ========== 第4步：查询数据库并重建缓存 ==========
                // 只有获取锁且缓存确实不存在的线程，才会执行到这里
                log.info("    [线程{}][互斥锁] 获取锁成功，查询数据库...", threadNum);
                // 计数器+1，用于统计(10个并发中只有1次会执行这里)
                dbQueries.incrementAndGet();
                // 查询数据库(模拟耗时200ms)
                String dbData = queryDatabase();
                // 将结果写入Redis缓存，设置60秒过期时间
                jedis.setex(key, 60, dbData);
                // 返回数据库查询结果
                return dbData;

            } finally {
                // ========== 第5步：释放互斥锁 ==========
                // finally确保无论是否发生异常，锁都会被释放
                // 如果不释放，会导致其他线程永远等待(死锁)
                releaseLock(jedis, lockKey);
            }
        }
    }

    /**
     * 尝试获取分布式互斥锁
     *
     * 实现原理：使用Redis的SET命令的NX和EX参数
     *   - NX (Not eXists): 只有key不存在时才设置成功
     *   - EX (EXpire): 设置key的过期时间(秒)
     *
     * 为什么需要过期时间？
     *   防止死锁：如果获取锁的线程在释放锁之前崩溃，锁永远不会被释放
     *   设置过期时间后，即使线程崩溃，锁也会自动过期释放
     *
     * @param jedis          Redis连接
     * @param lockKey        锁的key (格式: lock:product:100)
     * @param expireSeconds  锁过期时间(秒)，必须大于业务执行时间
     * @return true=获取锁成功, false=获取锁失败(key已存在)
     */
    private boolean tryLock(Jedis jedis, String lockKey, int expireSeconds) {
        // SetParams.nx() = 只在key不存在时设置
        // SetParams.ex(expireSeconds) = 设置过期时间
        SetParams params = SetParams.setParams().nx().ex(expireSeconds);
        // 执行SET lockKey "1" NX EX expireSeconds
        String result = jedis.set(lockKey, "1", params);
        // Redis返回"OK"表示设置成功，即获取锁成功
        return "OK".equals(result);
    }

    /**
     * 释放分布式互斥锁
     *
     * 注意：这里简单删除，实际生产环境需要验证锁的持有者
     *       防止误删其他线程的锁(如锁过期后被其他线程获取)
     *
     * @param jedis    Redis连接
     * @param lockKey  锁的key
     */
    private void releaseLock(Jedis jedis, String lockKey) {
        // 直接删除key释放锁
        // Redis的del命令是原子操作，不会出现竞态条件
        jedis.del(lockKey);
    }

    /**
     * 模拟缓存击穿 - 逻辑过期防护
     */
    private void simulateCacheBreakdownWithLogicalExpire() {
        AtomicInteger dbQueries = new AtomicInteger(0);
        CountDownLatch latch = new CountDownLatch(10);
        List<CompletableFuture<Void>> rebuildFutures = new CopyOnWriteArrayList<>();

        // 使用逻辑过期方式存储数据
        try (Jedis jedis = jedisPool.getResource()) {
            // 格式: expireTime|data (永不过期，但记录逻辑过期时间)
            long expireTime = System.currentTimeMillis() + 2000; // 2秒后逻辑过期
            String value = expireTime + "|ID:100, Name:热门商品, Price:999, Stock:100";
            jedis.set("product:100", value); // 不设置TTL，永不过期
        }

        log.info("热点数据已设置（逻辑过期时间2秒），等待过期...\n");
        sleep(2500);

        log.info("逻辑过期时间已到，10个并发请求同时到达（使用逻辑过期）\n");

        for (int i = 0; i < 10; i++) {
            final int threadNum = i + 1;
            executorService.submit(() -> {
                try {
                    log.info("  [线程{}] 开始查询", threadNum);

                    String result = getWithLogicalExpire("product:100", dbQueries, threadNum, rebuildFutures);
                    log.info("  [线程{}] 获取结果: {}", threadNum,
                            result.length() > 30 ? result.substring(0, 30) + "..." : result);
                } catch (Exception e) {
                    log.error("[线程{}] 出错", threadNum, e);
                } finally {
                    latch.countDown();
                }
            });
        }

        try {
            // 等待所有查询线程完成
            latch.await(10, TimeUnit.SECONDS);
            // 等待所有异步重建任务完成
            CompletableFuture.allOf(rebuildFutures.toArray(new CompletableFuture[0]))
                    .get(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException e) {
            log.warn("等待异步重建任务超时或出错", e);
        }

        log.info("  ┌─────────────────────────────────────────────┐");
        log.info("  │           缓存击穿结果 (逻辑过期防护)        │");
        log.info("  ├─────────────────────────────────────────────┤");
        log.info("  │  并发请求数:            10                   │");
        log.info("  │  数据库查询次数:        {} ✓                 │", dbQueries.get());
        log.info("  │  效果:                  旧数据立即返回        │");
        log.info("  │  特点:                  异步重建缓存          │");
        log.info("  └─────────────────────────────────────────────┘");
    }

    /**
     * 逻辑过期实现
     */
    private String getWithLogicalExpire(String key, AtomicInteger dbQueries, int threadNum,
                                        List<CompletableFuture<Void>> rebuildFutures) {
        try (Jedis jedis = jedisPool.getResource()) {
            String cached = jedis.get(key);

            if (cached == null) {
                return "数据不存在";
            }

            // 解析逻辑过期时间和数据
            int separatorIndex = cached.indexOf('|');
            if (separatorIndex == -1) {
                return cached;
            }

            long expireTime = Long.parseLong(cached.substring(0, separatorIndex));
            String data = cached.substring(separatorIndex + 1);

            // 未过期，直接返回
            if (expireTime > System.currentTimeMillis()) {
                return data;
            }

            // 已过期，尝试获取锁重建缓存
            log.info("    [线程{}] 逻辑过期，尝试重建缓存...", threadNum);

            String lockKey = "lock:" + key;
            boolean locked = tryLock(jedis, lockKey, 5);

            if (locked) {
                // 获取锁成功，开启异步线程重建缓存
                log.info("    [线程{}] 获取重建锁，提交异步重建任务", threadNum);
                CompletableFuture<Void> future = CompletableFuture.runAsync(() -> {
                    try (Jedis j = jedisPool.getResource()) {
                        dbQueries.incrementAndGet();
                        String dbData = queryDatabase();
                        long newExpireTime = System.currentTimeMillis() + 60000;
                        j.set(key, newExpireTime + "|" + dbData);
                        log.info("    [异步重建] 缓存重建完成");
                    }
                });
                rebuildFutures.add(future);
            }

            // 立即返回旧数据（保证可用性）
            return data + " (旧数据)";
        }
    }

    private String queryDatabase() {
        try (Connection conn = dataSource.getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT * FROM users WHERE id = 100")) {

            // 模拟数据库查询耗时
            sleep(200);

            if (rs.next()) {
                return String.format("ID:%d, Name:%s, Email:%s",
                        rs.getInt("id"),
                        rs.getString("name"),
                        rs.getString("email"));
            }
            return "ID:100, Name:热门商品, Price:999, Stock:100";
        } catch (SQLException e) {
            log.error("数据库查询失败", e);
            return "ID:100, Name:热门商品, Price:999, Stock:100";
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
        log.info("\n========== 缓存击穿防护方案总结 ==========");
        log.info("");
        log.info("缓存击穿：热点key在高并发下突然过期，大量请求同时打到数据库");
        log.info("");
        log.info("┌─────────────────┬────────────┬────────────┬─────────────────────────────┐");
        log.info("│     方案        │ 数据库压力 │ 代码复杂度 │ 适用场景                    │");
        log.info("├─────────────────┼────────────┼────────────┼─────────────────────────────┤");
        log.info("│ 无防护          │    极高    │    低      │ 不推荐                      │");
        log.info("│ 互斥锁          │    低      │    中      │ 一致性要求高，性能要求一般  │");
        log.info("│ 逻辑过期        │    低      │    高      │ 性能要求高，可接受旧数据    │");
        log.info("│ 热点key永不过期 │    无      │    低      │ 更新频率低的热点数据        │");
        log.info("└─────────────────┴────────────┴────────────┴─────────────────────────────┘");
        log.info("");
        log.info("推荐方案：");
        log.info("  - 一致性要求高：互斥锁");
        log.info("  - 可用性要求高：逻辑过期");
        log.info("  - 静态热点数据：永不过期 + 定时更新");
    }
}
