package com.hike.contact.tenant.routing;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hike.contact.config.AppProperties;
import com.hike.contact.master.entity.ConnectionConfig;
import com.hike.contact.exception.TenantNotFoundException;
import com.hike.contact.master.repository.ConnectionConfigRepository;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.flywaydb.core.Flyway;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Service
public class TenantDataSourceManager {

    private static final String REDIS_CONFIG_PREFIX = "cfg:";
    private static final long IDLE_EVICTION_THRESHOLD_MS = 30 * 60 * 1000L; // 30 minutes

    private final ConcurrentHashMap<String, HikariDataSource> pool = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Long> lastAccessTime = new ConcurrentHashMap<>();
    private final ConnectionConfigRepository connectionConfigRepository;
    private final StringRedisTemplate redisTemplate;
    private final AppProperties appProperties;
    private final ObjectMapper objectMapper;

    public TenantDataSourceManager(ConnectionConfigRepository connectionConfigRepository,
                                   StringRedisTemplate redisTemplate,
                                   AppProperties appProperties,
                                   ObjectMapper objectMapper) {
        this.connectionConfigRepository = connectionConfigRepository;
        this.redisTemplate = redisTemplate;
        this.appProperties = appProperties;
        this.objectMapper = objectMapper;
    }

    public DataSource getOrCreateDataSource(String apiDomain) {
        lastAccessTime.put(apiDomain, System.currentTimeMillis());
        return pool.computeIfAbsent(apiDomain, this::createDataSource);
    }

    public void ensureDataSource(String apiDomain) {
        if (pool.containsKey(apiDomain)) {
            lastAccessTime.put(apiDomain, System.currentTimeMillis());
            return;
        }
        ConnectionConfig config = loadConnectionConfig(apiDomain);
        if (config == null) {
            throw new TenantNotFoundException("Tenant not found: " + apiDomain);
        }
        getOrCreateDataSource(apiDomain);
    }

    private HikariDataSource createDataSource(String apiDomain) {
        log.info("Creating datasource for tenant '{}'", apiDomain);

        ConnectionConfig config = loadConnectionConfig(apiDomain);
        if (config == null) {
            throw new TenantNotFoundException("Tenant not found: " + apiDomain);
        }

        String jdbcUrl = String.format(
                "jdbc:mysql://%s:%d/%s?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC",
                config.getDbHost(), config.getDbPort(), config.getDbName());

        HikariConfig hikariConfig = new HikariConfig();
        hikariConfig.setJdbcUrl(jdbcUrl);
        hikariConfig.setUsername(config.getDbUsername());
        hikariConfig.setPassword(decryptPassword(config.getDbPasswordEnc()));
        hikariConfig.setDriverClassName("com.mysql.cj.jdbc.Driver");
        hikariConfig.setPoolName("tenant-" + apiDomain);
        hikariConfig.setMaximumPoolSize(20);
        hikariConfig.setMinimumIdle(5);
        hikariConfig.setConnectionTimeout(5000);
        hikariConfig.setIdleTimeout(300000);
        hikariConfig.setMaxLifetime(600000);

        HikariDataSource dataSource = new HikariDataSource(hikariConfig);

        runTenantMigrations(dataSource, apiDomain);

        log.info("Datasource created and migrations applied for tenant '{}'", apiDomain);
        return dataSource;
    }

    private void runTenantMigrations(DataSource dataSource, String apiDomain) {
        try {
            Flyway.configure()
                    .dataSource(dataSource)
                    .locations("classpath:db/migration/tenant")
                    .baselineOnMigrate(true)
                    .load()
                    .migrate();
            log.debug("Flyway migrations completed for tenant '{}'", apiDomain);
        } catch (Exception e) {
            log.error("Failed to run Flyway migrations for tenant '{}': {}", apiDomain, e.getMessage(), e);
            throw new RuntimeException("Tenant migration failed for " + apiDomain, e);
        }
    }

    private ConnectionConfig loadConnectionConfig(String apiDomain) {
        String redisKey = REDIS_CONFIG_PREFIX + apiDomain;

        // Try Redis cache first
        try {
            String cached = redisTemplate.opsForValue().get(redisKey);
            if (cached != null) {
                log.debug("Loaded tenant config from Redis cache for '{}'", apiDomain);
                return objectMapper.readValue(cached, ConnectionConfig.class);
            }
        } catch (Exception e) {
            log.warn("Failed to read tenant config from Redis for '{}': {}", apiDomain, e.getMessage());
        }

        // Fallback to database
        ConnectionConfig config = connectionConfigRepository.findByApiDomain(apiDomain)
                .filter(ConnectionConfig::isActive)
                .orElse(null);

        if (config != null) {
            cacheConnectionConfig(redisKey, config);
        }

        return config;
    }

    private void cacheConnectionConfig(String redisKey, ConnectionConfig config) {
        try {
            String json = objectMapper.writeValueAsString(config);
            redisTemplate.opsForValue().set(redisKey, json,
                    Duration.ofMinutes(appProperties.getCache().getTenantConfigTtlMinutes()));
            log.debug("Cached tenant config in Redis: {}", redisKey);
        } catch (JsonProcessingException e) {
            log.warn("Failed to serialize tenant config to Redis: {}", e.getMessage());
        }
    }

    /**
     * Stub for AES password decryption. Currently returns the value as-is.
     * Real AES-256 decryption to be implemented.
     */
    private String decryptPassword(String encrypted) {
        // TODO: Implement AES-256 decryption
        return encrypted;
    }

    @Scheduled(fixedDelay = 600000)
    public void evictIdleDataSources() {
        long now = System.currentTimeMillis();
        for (Map.Entry<String, Long> entry : lastAccessTime.entrySet()) {
            String apiDomain = entry.getKey();
            long lastAccess = entry.getValue();
            if (now - lastAccess > IDLE_EVICTION_THRESHOLD_MS) {
                HikariDataSource ds = pool.remove(apiDomain);
                lastAccessTime.remove(apiDomain);
                if (ds != null && !ds.isClosed()) {
                    log.info("Evicting idle datasource for tenant '{}' (idle for {} ms)",
                            apiDomain, now - lastAccess);
                    ds.close();
                }
            }
        }
    }

    public void invalidateConfig(String apiDomain) {
        log.info("Invalidating config for tenant '{}'", apiDomain);
        String redisKey = REDIS_CONFIG_PREFIX + apiDomain;
        try {
            redisTemplate.delete(redisKey);
        } catch (Exception e) {
            log.warn("Failed to delete Redis key '{}': {}", redisKey, e.getMessage());
        }
        HikariDataSource ds = pool.remove(apiDomain);
        lastAccessTime.remove(apiDomain);
        if (ds != null && !ds.isClosed()) {
            ds.close();
            log.info("Closed datasource pool for tenant '{}'", apiDomain);
        }
    }

    @PreDestroy
    public void shutdown() {
        log.info("Shutting down all tenant datasource pools ({} active)", pool.size());
        pool.forEach((tenant, ds) -> {
            if (!ds.isClosed()) {
                ds.close();
                log.debug("Closed datasource pool for tenant '{}'", tenant);
            }
        });
        pool.clear();
        lastAccessTime.clear();
    }
}
