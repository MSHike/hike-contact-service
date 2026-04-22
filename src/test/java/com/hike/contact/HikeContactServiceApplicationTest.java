package com.hike.contact;

import com.hike.contact.tenant.routing.TenantDataSourceManager;
import org.junit.jupiter.api.Test;
import org.redisson.api.RedissonClient;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration;
import org.springframework.boot.autoconfigure.data.redis.RedisRepositoriesAutoConfiguration;
import org.springframework.boot.actuate.autoconfigure.jdbc.DataSourceHealthContributorAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.core.KafkaTemplate;

@SpringBootTest
@EnableAutoConfiguration(exclude = {
        RedisAutoConfiguration.class,
        RedisRepositoriesAutoConfiguration.class,
        org.redisson.spring.starter.RedissonAutoConfigurationV2.class,
        DataSourceHealthContributorAutoConfiguration.class
})
class HikeContactServiceApplicationTest {

    @MockBean
    private TenantDataSourceManager tenantDataSourceManager;

    @MockBean
    private RedisConnectionFactory redisConnectionFactory;

    @MockBean
    private StringRedisTemplate stringRedisTemplate;

    @MockBean
    private RedissonClient redissonClient;

    @MockBean
    private KafkaTemplate<String, Object> kafkaTemplate;

    @Test
    void contextLoads() {
        // Verifies the Spring application context loads without errors.
        // External dependencies (Redis, Kafka, tenant DBs) are mocked.
        // DataSource health check excluded since TenantRoutingDataSource
        // overrides afterPropertiesSet() as no-op.
    }
}
