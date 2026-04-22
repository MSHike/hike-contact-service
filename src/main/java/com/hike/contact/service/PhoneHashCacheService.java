package com.hike.contact.service;

import com.hike.contact.config.AppProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Resolves hashed phone numbers to user IDs via Redis cache.
 * Cache is populated by USER_REGISTERED Kafka events processed through ContactUpgradeService.
 * Key format: {apiDomain}:phone:{hash} -> userId (string)
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PhoneHashCacheService {

    private final StringRedisTemplate redisTemplate;
    private final AppProperties appProperties;

    /**
     * Resolves a batch of hashed phone numbers to user IDs using Redis MGET.
     *
     * @param apiDomain  the tenant domain used as key prefix
     * @param hashedPhones list of hashed phone strings to resolve
     * @return map of hashedPhone -> userId for matches only; never null
     */
    public Map<String, Long> resolveHashes(String apiDomain, List<String> hashedPhones) {
        if (apiDomain == null || hashedPhones == null || hashedPhones.isEmpty()) {
            return Collections.emptyMap();
        }

        List<String> keys = hashedPhones.stream()
                .map(hash -> buildKey(apiDomain, hash))
                .toList();

        List<String> values;
        try {
            values = redisTemplate.opsForValue().multiGet(keys);
        } catch (Exception e) {
            log.error("Redis MGET failed for {} keys in domain '{}': {}", keys.size(), apiDomain, e.getMessage());
            return Collections.emptyMap();
        }

        if (values == null) {
            return Collections.emptyMap();
        }

        Map<String, Long> resolved = new HashMap<>();
        for (int i = 0; i < hashedPhones.size(); i++) {
            String value = values.get(i);
            if (value != null) {
                try {
                    resolved.put(hashedPhones.get(i), Long.parseLong(value));
                } catch (NumberFormatException e) {
                    log.warn("Invalid userId value in Redis for key '{}': {}", keys.get(i), value);
                }
            }
        }

        log.debug("Resolved {}/{} phone hashes for domain '{}'", resolved.size(), hashedPhones.size(), apiDomain);
        return resolved;
    }

    /**
     * Caches a single phone hash -> userId mapping with configured TTL.
     *
     * @param apiDomain   the tenant domain
     * @param hashedPhone the hashed phone number
     * @param userId      the user ID to associate
     */
    public void cachePhoneHash(String apiDomain, String hashedPhone, Long userId) {
        if (apiDomain == null || hashedPhone == null || userId == null) {
            log.warn("Skipping cache for null input: apiDomain={}, hash={}, userId={}", apiDomain, hashedPhone, userId);
            return;
        }

        String key = buildKey(apiDomain, hashedPhone);
        Duration ttl = Duration.ofHours(appProperties.getCache().getPhoneHashTtlHours());
        try {
            redisTemplate.opsForValue().set(key, userId.toString(), ttl);
            log.debug("Cached phone hash '{}' -> userId {} with TTL {}h", key, userId, ttl.toHours());
        } catch (Exception e) {
            log.error("Failed to cache phone hash '{}': {}", key, e.getMessage());
        }
    }

    /**
     * Evicts a single phone hash entry from the cache.
     *
     * @param apiDomain   the tenant domain
     * @param hashedPhone the hashed phone number to evict
     */
    public void evictPhoneHash(String apiDomain, String hashedPhone) {
        if (apiDomain == null || hashedPhone == null) {
            return;
        }

        String key = buildKey(apiDomain, hashedPhone);
        try {
            redisTemplate.delete(key);
            log.debug("Evicted phone hash cache key '{}'", key);
        } catch (Exception e) {
            log.error("Failed to evict phone hash '{}': {}", key, e.getMessage());
        }
    }

    private String buildKey(String apiDomain, String hashedPhone) {
        return apiDomain + ":phone:" + hashedPhone;
    }
}
