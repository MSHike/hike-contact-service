package com.hike.contact.health;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;

@Slf4j
@Component
public class ServiceHealthIndicator implements HealthIndicator {

    private final StringRedisTemplate redisTemplate;
    private final DataSource masterDataSource;

    public ServiceHealthIndicator(
            StringRedisTemplate redisTemplate,
            @Qualifier("masterDataSource") DataSource masterDataSource) {
        this.redisTemplate = redisTemplate;
        this.masterDataSource = masterDataSource;
    }

    @Override
    public Health health() {
        Health.Builder builder = new Health.Builder();
        boolean healthy = true;

        // Check Redis connectivity
        try {
            String pong = redisTemplate.getConnectionFactory().getConnection().ping();
            builder.withDetail("redis", "connected (PING=" + pong + ")");
        } catch (Exception e) {
            log.warn("Redis health check failed: {}", e.getMessage());
            builder.withDetail("redis", "unavailable: " + e.getMessage());
            healthy = false;
        }

        // Check master DB connectivity
        try (Connection conn = masterDataSource.getConnection()) {
            if (conn.isValid(2)) {
                builder.withDetail("masterDb", "connected");
            } else {
                builder.withDetail("masterDb", "connection invalid");
                healthy = false;
            }
        } catch (Exception e) {
            log.warn("Master DB health check failed: {}", e.getMessage());
            builder.withDetail("masterDb", "unavailable: " + e.getMessage());
            healthy = false;
        }

        return healthy ? builder.up().build() : builder.down().build();
    }
}
