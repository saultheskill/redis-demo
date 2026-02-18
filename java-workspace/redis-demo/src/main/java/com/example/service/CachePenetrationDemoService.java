package com.example.service;

import com.example.bloomfilter.RedisBloomFilter;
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

/**
 * 缓存穿透问题演示服务
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CachePenetrationDemoService {

    private final JedisPool jedisPool;
    private final DataSource dataSource;
    private final RedisBloomFilter bloomFilter;

    public void run() {
        log.info("========== 缓存穿透攻击演示 ==========\n");

        // 清理缓存
        cleanCache();

        log.info("【场景1】模拟攻击：查询10个随机不存在的用户ID（无防护）");
        simulateAttackWithoutProtection(10);

        log.info("\n【场景2】同样攻击：查询10个随机不存在的用户ID（布隆过滤器防护）");
        simulateAttackWithBloomFilter(10);

        log.info("\n【场景3】正常查询：查询数据库中存在的用户ID");
        simulateNormalQuery();

        printSummary();
    }

    /**
     * 模拟攻击 - 无防护
     */
    private void simulateAttackWithoutProtection(int count) {
        int dbQueries = 0;
        int cacheMiss = 0;

        log.info("  开始处理 {} 个请求，用户ID范围: 10000-{}\n", count, 10000 + count - 1);

        for (int i = 0; i < count; i++) {
            String userId = String.valueOf(10000 + i); // 10000-10009 肯定不存在

            log.info("  【请求 {}】查询用户ID={}", i + 1, userId);
            log.info("    Step 1 - 无防护层，直接查询Redis缓存");

            // 直接查缓存
            try (Jedis jedis = jedisPool.getResource()) {
                String cached = jedis.get("user:" + userId);

                if (cached == null) {
                    cacheMiss++;
                    log.info("    Step 2 - Redis缓存未命中，准备查询数据库 ⚠️");

                    // 缓存未命中，查数据库
                    dbQueries++;
                    try (Connection conn = dataSource.getConnection();
                         Statement stmt = conn.createStatement()) {
                        stmt.executeQuery("SELECT * FROM users WHERE id = " + userId);
                        log.info("    Step 3 - 数据库查询执行完成\n");
                    } catch (SQLException e) {
                        log.error("    Step 3 - 数据库查询失败", e);
                    }
                } else {
                    log.info("    Step 2 - Redis缓存命中: {}\n", cached);
                }
            }
        }

        log.warn("  ┌─────────────────────────────────────────────┐");
        log.warn("  │              攻击结果汇总 (无防护)            │");
        log.warn("  ├─────────────────────────────────────────────┤");
        log.warn("  │  总请求数:              {}                    │", count);
        log.warn("  │  缓存命中:              0 (攻击的都是不存在ID)│");
        log.warn("  │  缓存未命中:            {}                    │", cacheMiss);
        log.warn("  │  数据库查询:            {} ❌                  │", dbQueries);
        log.warn("  │  数据库压力:            100%                  │");
        log.warn("  └─────────────────────────────────────────────┘");
    }

    /**
     * 模拟攻击 - 有布隆过滤器防护
     */
    private void simulateAttackWithBloomFilter(int count) {
        int blockedByBloomFilter = 0;
        int dbQueries = 0;

        log.info("  [防护启动] 启用三层防护架构：布隆过滤器 → Redis缓存 → MySQL数据库");
        log.info("  [防护启动] 开始处理 {} 个攻击请求，用户ID范围: 10000-{}\n", count, 10000 + count - 1);

        for (int i = 0; i < count; i++) {
            String userId = String.valueOf(10000 + i);

            log.info("  【请求 {}/{}】开始防护处理，目标用户ID={}", i + 1, count, userId);
            log.info("    防护流程: 布隆过滤器检查 → 缓存查询 → 数据库查询(如需要)");

            // 第1步：布隆过滤器检查
            boolean mightExist = bloomFilter.mightContain(userId);
            log.info("    Step 1 - 布隆过滤器检查: {}", mightExist ? "可能存在 ⚠️" : "肯定不存在 ✓");

            if (!mightExist) {
                // 布隆过滤器拦截
                blockedByBloomFilter++;
                log.info("    Step 2 - 处理结果: 被布隆过滤器拦截，直接返回null\n");
            } else {
                // 布隆过滤器放行（误判），需要查数据库
                dbQueries++;
                log.info("    Step 2 - 布隆过滤器放行，准备查询数据存储层...");
                String result = bloomFilter.getUserWithBloomFilter(userId);
                log.info("    Step 3 - 处理结果: 数据库查询完成，结果={}\n", result);
            }
        }

        log.info("  ┌─────────────────────────────────────────────┐");
        log.info("  │              防护结果汇总                    │");
        log.info("  ├─────────────────────────────────────────────┤");
        log.info("  │  总请求数:              {}                    │", count);
        log.info("  │  布隆过滤器拦截:        {} (节省数据库查询)    │", blockedByBloomFilter);
        log.info("  │  误判放行数:            {} (布隆过滤器误判)    │", dbQueries);
        log.info("  │  实际数据库查询:        {}                    │", dbQueries);
        log.info("  │  拦截率:                {}%                   │", String.format("%.1f", blockedByBloomFilter * 100.0 / count));
        log.info("  └─────────────────────────────────────────────┘");
    }

    /**
     * 正常查询存在的用户
     */
    private void simulateNormalQuery() {
        log.info("查询存在的用户ID=1:");
        String user = bloomFilter.getUserWithBloomFilter("1");
        log.info("结果: {}", user);

        log.info("\n再次查询用户ID=1（走缓存）:");
        user = bloomFilter.getUserWithBloomFilter("1");
        log.info("结果: {}", user);
    }

    private void cleanCache() {
        try (Jedis jedis = jedisPool.getResource()) {
            for (int i = 10000; i < 10020; i++) {
                jedis.del("user:" + i);
            }
        }
        log.info("已清理测试缓存");
    }

    private void printSummary() {
        log.info("\n========== 总结 ==========");
        log.info("缓存穿透防护方案对比：");
        log.info("");
        log.info("┌─────────────────┬────────────┬────────────┬────────────┐");
        log.info("│     方案        │ 重复ID攻击 │ 随机ID攻击 │  实现成本  │");
        log.info("├─────────────────┼────────────┼────────────┼────────────┤");
        log.info("│ 无防护          │    ❌      │    ❌      │    无      │");
        log.info("│ 缓存空值        │    ✅      │    ❌      │    低      │");
        log.info("│ 布隆过滤器      │    ✅      │    ✅      │    中      │");
        log.info("│ 缓存空值+布隆   │    ✅      │    ✅      │    中      │");
        log.info("└─────────────────┴────────────┴────────────┴────────────┘");
        log.info("");
        log.info("推荐方案：布隆过滤器 + 缓存空值 + 接口限流 组合使用");
    }
}
