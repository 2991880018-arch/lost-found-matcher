package com.lsh.lostfound.util;

import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Properties;

/**
 * 数据库与外置配置工具类。
 * 职责：
 * 1. 从外置 config.properties 读取数据库连接与匹配阈值（支持环境变量覆盖）；
 * 2. 口令与密钥绝不硬编码进 Java 源码；
 * 3. 提供连接获取与自动建库辅助方法，所有 I/O 与 JDBC 资源均由 try-with-resources 关闭。
 */
public final class DbUtil {

    public static final String DEFAULT_CONFIG_NAME = "config.properties";

    private DbUtil() {
    }

    /**
     * 加载默认配置文件（优先环境变量覆盖，其次 classpath 下 config.properties，再次项目根目录文件）。
     */
    public static Properties loadDefaultProperties() {
        return loadProperties(DEFAULT_CONFIG_NAME, true);
    }

    /**
     * 按指定文件名加载配置，支持用于正常流程与异常配置兜底测试。
     *
     * @param resourceName        配置文件名（如 config.properties）
     * @param allowEnvOverride    是否允许使用 DB_URL / DB_USER / DB_PASSWORD 环境变量覆盖
     * @return 加载完成的 Properties 对象
     */
    public static Properties loadProperties(String resourceName, boolean allowEnvOverride) {
        Properties props = new Properties();
        boolean loadedFromFile = false;

        // 1. 优先从 classpath (src/main/resources) 读取，显式按 UTF-8 解析，使用 try-with-resources 自动关闭流
        try (InputStream in = DbUtil.class.getClassLoader().getResourceAsStream(resourceName)) {
            if (in != null) {
                try (InputStreamReader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                    props.load(reader);
                }
                loadedFromFile = true;
            }
        } catch (IOException e) {
            throw new IllegalStateException("读取类路径配置文件失败：" + resourceName + " -> " + e.getMessage(), e);
        }

        // 2. 若类路径未命中，回退检查当前工作目录或 src/main/resources 物理路径（兼容 VS Code 不同启动目录）
        if (!loadedFromFile) {
            Path[] fallbacks = new Path[]{
                    Path.of(resourceName),
                    Path.of("src", "main", "resources", resourceName)
            };
            for (Path path : fallbacks) {
                if (Files.exists(path)) {
                    try (InputStream fileIn = new FileInputStream(path.toFile());
                         InputStreamReader reader = new InputStreamReader(fileIn, StandardCharsets.UTF_8)) {
                        props.load(reader);
                        loadedFromFile = true;
                        break;
                    } catch (IOException e) {
                        throw new IllegalStateException("读取本地配置文件失败：" + path + " -> " + e.getMessage(), e);
                    }
                }
            }
        }

        // 3. 环境变量优先覆盖（便于部署与无密注入）
        if (allowEnvOverride) {
            overrideIfPresent(props, "DB_URL", "db.url");
            overrideIfPresent(props, "DB_USER", "db.user");
            overrideIfPresent(props, "DB_PASSWORD", "db.password");
            overrideIfPresent(props, "MATCH_THRESHOLD", "match.threshold");
        }

        if (!loadedFromFile && props.getProperty("db.url") == null) {
            throw new IllegalStateException(
                    "找不到配置文件 [" + resourceName + "]，请先将 config.example.properties 复制为 config.properties 并填入数据库口令");
        }

        String url = props.getProperty("db.url");
        String user = props.getProperty("db.user");
        if (url == null || url.isBlank() || user == null || user.isBlank()) {
            throw new IllegalStateException("数据库配置不完整：db.url 与 db.user 不能为空");
        }
        return props;
    }

    /**
     * 根据给定的 Properties 建立 JDBC 连接。
     */
    public static Connection getConnection(Properties props) throws SQLException {
        String url = props.getProperty("db.url");
        String user = props.getProperty("db.user");
        String password = props.getProperty("db.password", "");
        // 设置快速失败超时，避免错误端口或断网时长时间挂起
        DriverManager.setLoginTimeout(4);
        return DriverManager.getConnection(url, user, password);
    }

    /**
     * 首次运行时确保目标 MySQL 数据库（如 lost_found）已创建，避免因未手动建库导致连接失败。
     * 全程使用 PreparedStatement 与 try-with-resources 关闭连接。
     */
    public static void ensureDatabaseExists(Properties props) throws SQLException {
        String fullUrl = props.getProperty("db.url", "").trim();
        int slashIdx = fullUrl.indexOf("//");
        if (!fullUrl.startsWith("jdbc:mysql://") || slashIdx < 0) {
            return;
        }
        int dbSlash = fullUrl.indexOf('/', slashIdx + 2);
        if (dbSlash < 0) {
            return;
        }
        int queryIdx = fullUrl.indexOf('?', dbSlash + 1);
        String dbName = (queryIdx > 0)
                ? fullUrl.substring(dbSlash + 1, queryIdx)
                : fullUrl.substring(dbSlash + 1);
        // 仅当库名为合法标识符时自动建库
        if (dbName.isBlank() || !dbName.matches("[a-zA-Z0-9_]+")) {
            return;
        }

        String params = (queryIdx > 0) ? fullUrl.substring(queryIdx) : "";
        String serverRootUrl = fullUrl.substring(0, dbSlash + 1) + params;
        String createDbSql = "CREATE DATABASE IF NOT EXISTS " + dbName
                + " DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci";

        DriverManager.setLoginTimeout(4);
        try (Connection rootConn = DriverManager.getConnection(
                serverRootUrl,
                props.getProperty("db.user"),
                props.getProperty("db.password", ""));
             PreparedStatement ps = rootConn.prepareStatement(createDbSql)) {
            ps.executeUpdate();
        }
    }

    /**
     * 读取匹配得分阈值配置，格式非法时自动回退到默认值 60。
     */
    public static int parseMatchThreshold(Properties props) {
        String raw = props.getProperty("match.threshold", "60").trim();
        try {
            int val = Integer.parseInt(raw);
            return (val >= 1 && val <= 100) ? val : 60;
        } catch (NumberFormatException e) {
            return 60;
        }
    }

    private static void overrideIfPresent(Properties props, String envKey, String propKey) {
        String val = System.getenv(envKey);
        if (val != null && !val.isBlank()) {
            props.setProperty(propKey, val.trim());
        }
    }
}
