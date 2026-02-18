# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Overview

This is a Docker-based **Spring Boot** development environment for learning Redis and MySQL integration, with a focus on cache penetration protection patterns. It includes:
- Java 8 + Maven + Spring Boot 2.7.18
- Redis 7 with persistence and authentication
- MySQL 5.7 with UTF-8 support
- RedisInsight (web-based Redis GUI)
- Bloom filter implementation for cache penetration protection

## Docker Services

Start all services:
```bash
docker-compose up -d
```

View logs:
```bash
docker-compose logs -f [service]
```

Services defined in `docker-compose.yml`:

| Service | Container Name | Host Port | Internal Address |
|---------|---------------|-----------|------------------|
| Redis | redis | 6379 | redis:6379 |
| MySQL | mysql | 3306 | mysql:3306 |
| Java Dev | java-dev | - | java-dev (within network) |
| RedisInsight | redisinsight | 5540 | http://localhost:5540 |

## Service Credentials

### Redis
- Host: `redis` (from within Docker network) or `localhost` (from host)
- Port: 6379
- Password: `redis123`
- Configuration: `redis.conf`

### MySQL
- Host: `mysql` (from within Docker network) or `localhost` (from host)
- Port: 3306
- Database: `testdb`
- Root: `root` / `root123`
- User: `user` / `user123`
- Init SQL: `mysql/init.sql`

## Java Project

Location: `java-workspace/redis-demo/`

### Enter Development Container

```bash
docker exec -it java-dev bash
cd /workspace/redis-demo
```

### Build Commands

Compile:
```bash
mvn clean compile
```

Package (creates fat JAR with dependencies):
```bash
mvn clean package -DskipTests
# Output: target/redis-demo-1.0-SNAPSHOT.jar
```

Run:
```bash
# Via Spring Boot
mvn spring-boot:run

# Via JAR
java -jar target/redis-demo-1.0-SNAPSHOT.jar

# Interactive mode (with menu selection)
docker exec -it java-dev bash
cd /workspace/redis-demo
java -jar target/redis-demo-1.0-SNAPSHOT.jar
```

### Project Structure

```
java-workspace/redis-demo/
├── pom.xml                          # Spring Boot 2.7.18, Jedis 4.4.6, MySQL 8.0.33, Lombok, Guava
├── src/main/
│   ├── java/com/example/
│   │   ├── RedisDemoApplication.java              # Spring Boot 入口
│   │   ├── config/
│   │   │   ├── RedisConfig.java                   # JedisPool Bean 配置
│   │   │   ├── RedisProperties.java               # @ConfigurationProperties Redis配置
│   │   │   ├── BloomFilterProperties.java         # @ConfigurationProperties 布隆过滤器配置
│   │   │   └── CacheProperties.java               # @ConfigurationProperties 缓存配置
│   │   ├── bloomfilter/
│   │   │   └── RedisBloomFilter.java              # 布隆过滤器实现
│   │   ├── menu/
│   │   │   └── MenuService.java                   # 交互式菜单服务
│   │   └── service/
│   │       ├── CachePenetrationDemoService.java   # 缓存穿透演示服务
│   │       ├── CacheBreakdownDemoService.java     # 缓存击穿演示服务
│   │       └── CacheAvalancheDemoService.java     # 缓存雪崩演示服务
│   └── resources/
│       └── application.yml          # 所有配置集中管理
```

### Dependencies

- **Spring Boot 2.7.18** - 框架基础
- **Spring Boot JDBC** - 数据库连接池(HikariCP)
- **Jedis 4.4.6** - Redis Java client
- **mysql-connector-java 8.0.33** - MySQL JDBC driver
- **lombok** - 代码简化
- **guava 32.1.3-jre** - 布隆过滤器实现

## Interactive Menu

启动后显示交互式菜单：

```
╔══════════════════════════════════════════════════════════╗
║            Redis 缓存问题演示系统                         ║
╠══════════════════════════════════════════════════════════╣
║                                                          ║
║   [1] 缓存穿透演示 (Cache Penetration)                   ║
║       查询不存在的数据，绕过缓存攻击数据库                ║
║                                                          ║
║   [2] 缓存击穿演示 (Cache Breakdown)                     ║
║       热点key过期，大量并发请求打到数据库                 ║
║                                                          ║
║   [3] 缓存雪崩演示 (Cache Avalanche)                     ║
║       大量缓存同时过期，数据库压力剧增                    ║
║                                                          ║
║   [4] 运行所有演示                                       ║
║                                                          ║
║   [0] 退出程序                                           ║
║                                                          ║
╚══════════════════════════════════════════════════════════╝
```

非交互式环境自动运行所有演示。

## Configuration

所有配置集中在 `src/main/resources/application.yml`：

```yaml
# MySQL 配置
spring:
  datasource:
    url: jdbc:mysql://mysql:3306/testdb?...
    username: root
    password: root123

# Redis 配置
redis:
  host: redis
  port: 6379
  password: redis123

# 布隆过滤器配置
bloom-filter:
  expected-insertions: 10000
  false-positive-probability: 0.01

# 缓存配置
cache:
  ttl-normal: 300      # 正常数据过期时间(秒)
  ttl-null: 60         # 空值缓存过期时间(秒)
  key-prefix: "user:"  # 缓存Key前缀
```

## Architecture

### Cache Problem Examples

| Problem | Description | Solution |
|---------|-------------|----------|
| **Cache Penetration** | Query non-existent keys, bypass cache to attack DB | Bloom Filter + Cache null values |
| **Cache Breakdown** | Hot key expires, concurrent requests hit DB | Mutex lock / Logical expiration |
| **Cache Avalanche** | Many keys expire simultaneously, DB overloaded | Random TTL / Multi-level cache |

### Three-Layer Cache Defense Architecture

```
┌─────────────────────────────────────────────────────────────┐
│                      Request (user ID)                       │
└─────────────────────────────────────────────────────────────┘
                              │
                              ▼
┌─────────────────────────────────────────────────────────────┐
│ Layer 1: Bloom Filter (Guava)                               │
│ - In-memory probabilistic data structure                    │
│ - False positives possible, false negatives impossible      │
│ - Blocks ~99% of non-existent ID queries instantly          │
└─────────────────────────────────────────────────────────────┘
                              │ mightContain=true
                              ▼
┌─────────────────────────────────────────────────────────────┐
│ Layer 2: Redis Cache                                        │
│ - Key format: "user:{id}"                                   │
│ - Hit: return data                                          │
│ - Miss: check for "null" placeholder (short TTL)            │
│ - Absent: query database                                    │
└─────────────────────────────────────────────────────────────┘
                              │ cache miss
                              ▼
┌─────────────────────────────────────────────────────────────┐
│ Layer 3: MySQL Database                                     │
│ - Query: SELECT * FROM users WHERE id = ?                   │
│ - On hit: cache data in Redis (5 min TTL)                   │
│ - On miss: cache "null" placeholder (1 min TTL)             │
└─────────────────────────────────────────────────────────────┘
```

### Key Classes

**RedisBloomFilter.java**
- Uses Guava's `BloomFilter<String>` with configurable expected insertions and false positive rate
- `@PostConstruct` loads all user IDs from database at startup
- `getUserWithBloomFilter()`: Implements the three-layer lookup logic

**CachePenetrationDemoService.java**
- Demonstrates cache penetration attack and defense using Bloom filter
- Simulates 10 requests with non-existent IDs (10000-10009)
- Compares database query counts with/without protection

**CacheBreakdownDemoService.java**
- Demonstrates cache breakdown (hotspot key expiration) problem
- Simulates 10 concurrent requests when cache expires
- Implements three solutions:
  - No protection: All requests hit database
  - Mutex lock: Only one thread queries database, others wait
  - Logical expiration: Returns stale data immediately, async rebuild

**CacheAvalancheDemoService.java**
- Demonstrates cache avalanche (mass expiration) problem
- Simulates 20 caches expiring simultaneously with 20 concurrent requests
- Implements three solutions:
  - No protection: All 20 requests hit database
  - Random TTL: Distributes expiration time to reduce pressure
  - Multi-level cache: Local cache + Redis + DB

**MenuService.java**
- Interactive menu for selecting demos
- Auto-detects non-interactive environment and runs all demos

**Configuration Properties**
- `RedisProperties`: Maps `redis.*` from application.yml
- `BloomFilterProperties`: Maps `bloom-filter.*` from application.yml
- `CacheProperties`: Maps `cache.*` from application.yml

## Data Persistence

Docker volumes:
- `redis_data` - Redis persistence files
- `mysql_data` - MySQL data files
- `redisinsight_data` - RedisInsight state

Local directories (project root):
- `maven-cache/` - Maven dependencies (persistent across container restarts)
- `java-workspace/` - Java source code and target
