package com.hike.contact.kafka.consumer;

import com.hike.contact.kafka.event.UserRegisteredEvent;
import com.hike.contact.service.ContactUpgradeService;
import com.hike.contact.tenant.context.TenantContext;
import com.hike.contact.tenant.routing.TenantDataSourceManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class UserRegisteredConsumer {

    private final ContactUpgradeService upgradeService;
    private final TenantDataSourceManager tenantManager;

    @KafkaListener(
            topics = "${contact-service.kafka.topic.user-registered}",
            groupId = "${spring.kafka.consumer.group-id}"
    )
    public void onUserRegistered(UserRegisteredEvent event) {
        if (event.getApiDomain() == null || event.getUserId() == null || event.getHashedPhone() == null) {
            log.warn("Ignoring invalid UserRegisteredEvent: apiDomain={}, userId={}, hashedPhone={}",
                    event.getApiDomain(), event.getUserId(), event.getHashedPhone());
            return;
        }

        String apiDomain = event.getApiDomain().trim().toLowerCase();
        log.info("Received user-registered event: apiDomain='{}', userId={}, hashedPhone={}",
                apiDomain, event.getUserId(), event.getHashedPhone());

        tenantManager.ensureDataSource(apiDomain);
        TenantContext.setTenantId(apiDomain);
        try {
            upgradeService.upgradeContacts(apiDomain, event.getUserId(), event.getHashedPhone());
            log.info("Successfully processed user-registered event for userId={} in domain='{}'",
                    event.getUserId(), apiDomain);
        } catch (Exception e) {
            log.error("Failed to process user-registered event for userId={} in domain='{}': {}",
                    event.getUserId(), apiDomain, e.getMessage(), e);
        } finally {
            TenantContext.clear();
        }
    }
}
