package com.github.sparkzxl.mybatis.config;

import org.apache.ibatis.mapping.DatabaseIdProvider;
import org.apache.ibatis.mapping.VendorDatabaseIdProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.beans.factory.annotation.Value;

import java.util.Properties;

/**
 * description: 多数据库方言支持(MySQL / KingbaseES / PostgreSQL 三库)
 *
 * MyBatis databaseIdProvider 机制:按 JDBC DatabaseProductName 自动判定 databaseId,
 * Mapper XML 中同 id 语句按 databaseId 选择变体(databaseId="mysql" 原生 MySQL 语法 /
 * databaseId="pg" 标准 PG 语法),无 databaseId 的语句作为全方言兜底。
 *
 * 映射约定(重要):
 *   MySQL      → mysql  (真 MySQL:走 GROUP_CONCAT/DATE_FORMAT 等原生语法)
 *   KingbaseES → pg     (Kingbase 任意兼容模式均为双语法超集,实测 MySQL/PG 模式
 *                       皆原生支持 string_agg/to_char/LIMIT OFFSET,统一走 pg 变体;
 *                       databaseId 与 mybatis-plus.data.db-type 配置相互独立,互不影响)
 *   PostgreSQL → pg
 *
 * 与 nacos 数据源插件 / xxl-job databaseIdProvider 模式对齐:新增数据库 = 声明式
 * 加映射与变体,无需改 Java 代码。
 *
 * @author zhouxinlei 2026-11-16
 */
@Configuration
public class MybatisDatabaseIdConfig {

    private static final Logger logger = LoggerFactory.getLogger(MybatisDatabaseIdConfig.class);

    /**
     * 部署级映射覆盖(可选):MySQL 兼容模式 Kingbase 实例可覆盖为原生 MySQL 方言变体。
     * 格式: "Key1=Value1,Key2=Value2",例: mybatis-plus.data.database-id-overrides=KingbaseES=mysql
     * 不配置时使用下方默认映射(KingbaseES→pg,超集兼容已实测)。
     */
    @Value("${mybatis-plus.data.database-id-overrides:}")
    private String databaseIdOverrides;

    @Bean
    public DatabaseIdProvider databaseIdProvider() {
        VendorDatabaseIdProvider provider = new VendorDatabaseIdProvider();
        Properties props = new Properties();
        // key 为 DatabaseProductName 的包含匹配(大小写不敏感)
        props.setProperty("MySQL", "mysql");
        props.setProperty("MariaDB", "mysql");
        props.setProperty("KingbaseES", "pg");
        props.setProperty("Kingbase", "pg");
        props.setProperty("PostgreSQL", "pg");
        props.setProperty("Vastbase", "pg");
        props.setProperty("openGauss", "pg");
        if (databaseIdOverrides != null && !databaseIdOverrides.trim().isEmpty()) {
            for (String entry : databaseIdOverrides.split(",")) {
                String[] kv = entry.split("=", 2);
                if (kv.length == 2 && !kv[1].trim().isEmpty()) {
                    props.setProperty(kv[0].trim(), kv[1].trim());
                    logger.info("databaseId 映射覆盖: {} -> {}", kv[0].trim(), kv[1].trim());
                }
            }
        }
        provider.setProperties(props);
        logger.info("sparkzxl mybatis 多数据库方言支持已启用(mysql/kingbase/pg)");
        return provider;
    }
}
