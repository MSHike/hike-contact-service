package com.hike.contact.service;

import com.hike.contact.constants.ContactProperties;
import com.hike.contact.kafka.event.ContactEvent;
import com.hike.contact.kafka.producer.ContactEventProducer;
import com.hike.contact.tenant.entity.UserPhonebook;
import com.hike.contact.tenant.repository.ContactRepository;
import com.hike.contact.tenant.repository.UserPhonebookRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/**
 * Handles contact upgrades when a new user registers. Resolves pending phonebook entries
 * into matched forward+backward contact pairs and publishes upgrade events.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ContactUpgradeService {

    private final PhoneHashCacheService phoneHashCacheService;
    private final UserPhonebookRepository userPhonebookRepository;
    private final ContactRepository contactRepository;
    private final ContactEventProducer contactEventProducer;

    /**
     * Called when a new user registers. Caches the phone hash, finds all existing users who
     * had this phone number in their phonebook, and creates matched contact pairs.
     *
     * @param apiDomain   the tenant domain
     * @param newUserId   the ID of the newly registered user
     * @param hashedPhone the hashed phone number of the new user
     */
    @Transactional
    public void upgradeContacts(String apiDomain, Long newUserId, String hashedPhone) {
        if (apiDomain == null || newUserId == null || hashedPhone == null) {
            log.warn("Skipping contact upgrade: null input (apiDomain={}, newUserId={}, hashedPhone={})",
                    apiDomain, newUserId, hashedPhone);
            return;
        }

        log.info("Upgrading contacts for new user: apiDomain='{}', newUserId={}, hashedPhone={}",
                apiDomain, newUserId, hashedPhone);

        // 1. Cache the hash -> userId mapping in Redis
        phoneHashCacheService.cachePhoneHash(apiDomain, hashedPhone, newUserId);

        // 2. Find all phonebook rows where someone had this phone number
        List<UserPhonebook> phonebookEntries = userPhonebookRepository.findByHashedPhone(hashedPhone);

        if (phonebookEntries.isEmpty()) {
            log.debug("No phonebook entries found for hashedPhone={} in domain='{}'", hashedPhone, apiDomain);
            return;
        }

        log.info("Found {} phonebook entries to upgrade for hashedPhone={}", phonebookEntries.size(), hashedPhone);

        int upgradedCount = 0;
        for (UserPhonebook entry : phonebookEntries) {
            Long existingUserId = entry.getUserId();

            // Skip self-reference
            if (existingUserId.equals(newUserId)) {
                continue;
            }

            // 3a. Upsert forward entry: (existingUser -> newUser)
            contactRepository.upsertContact(existingUserId, newUserId,
                    entry.getContactName(), ContactProperties.FORWARD_MATCHED);

            // 3b. Upsert backward entry: (newUser -> existingUser)
            contactRepository.upsertContact(newUserId, existingUserId,
                    null, ContactProperties.BACKWARD_MATCHED);

            // 4. Publish CONTACT_UPGRADED event for the existing user
            contactEventProducer.publishContactEvent(apiDomain, ContactEvent.builder()
                    .apiDomain(apiDomain)
                    .type("CONTACT_UPGRADED")
                    .userId(existingUserId)
                    .contactUserId(newUserId)
                    .properties(ContactProperties.FORWARD_MATCHED)
                    .timestamp(Instant.now())
                    .build());

            upgradedCount++;
        }

        log.info("Contact upgrade completed: {} contacts upgraded for newUserId={} in domain='{}'",
                upgradedCount, newUserId, apiDomain);
    }
}
