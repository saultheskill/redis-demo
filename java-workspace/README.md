# Java Redis MySQL 学习项目

这个项目包含 Java 连接 Redis 和 MySQL 的示例代码。

## 项目结构

```
redis-demo/
├── pom.xml                      # Maven 配置文件
└── src/
    └── main/
        ├── java/com/example/
        │   └── Main.java        # 示例代码
        └── resources/           # 配置文件目录
```

## 环境信息

| 服务 | 地址 | 端口 | 认证信息 |
|------|------|------|----------|
| Redis | redis | 6379 | 密码: redis123 |
| MySQL | mysql | 3306 | root/root123 |

## 常用命令

### 进入 Java 容器

```bash
docker exec -it java-dev bash
```

### 编译项目

```bash
cd /workspace/redis-demo
mvn clean compile
```

### 运行程序

```bash
cd /workspace/redis-demo
mvn exec:java -Dexec.mainClass="com.example.Main"
# 或者
mvn clean package
java -jar target/redis-demo-1.0-SNAPSHOT.jar
```

### 单独测试 Redis

```bash
# 进入容器后
mvn dependency:build-classpath -Dmdep.outputFile=cp.txt
java -cp $(cat cp.txt):target/classes com.example.RedisExample
```

## 依赖说明

- **Jedis 4.4.6** - Redis Java 客户端
- **MySQL Connector 8.0.33** - MySQL JDBC 驱动
- **SLF4J 2.0.9** - 日志框架

## 学习建议

1. 先看 Main.java 中的代码注释
2. 尝试修改代码，增加新的操作
3. 使用 `mvn clean compile` 编译查看是否有错误
