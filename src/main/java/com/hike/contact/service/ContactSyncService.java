package com.hike.contact.service;

import com.hike.contact.config.AppProperties;
import com.hike.contact.constants.ContactProperties;
import com.hike.contact.dto.request.AddContactRequest;
import com.hike.contact.dto.request.ContactItem;
import com.hike.contact.dto.request.SyncContactsRequest;
import com.hike.contact.dto.response.AddContactResponse;
import com.hike.contact.dto.response.ContactChange;
import com.hike.contact.dto.response.ContactEntry;
import com.hike.contact.dto.response.ContactListResponse;
import com.hike.contact.dto.response.ContactUpdateResponse;
import com.hike.contact.dto.response.MatchedContact;
import com.hike.contact.dto.response.ReverseContact;
import com.hike.contact.dto.response.ReverseLookupResponse;
import com.hike.contact.dto.response.SyncContactsResponse;
import com.hike.contact.kafka.event.ContactEvent;
import com.hike.contact.kafka.producer.ContactEventProducer;
import com.hike.contact.tenant.context.TenantContext;
import com.hike.contact.tenant.entity.Contact;
import com.hike.contact.tenant.repository.ContactRepository;
import com.hike.contact.tenant.repository.UserPhonebookRepository;
import com.hike.contact.util.SyncTokenUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class ContactSyncService {

    private final ContactRepository contactRepository;
    private final UserPhonebookRepository userPhonebookRepository;
    private final PhoneHashCacheService phoneHashCacheService;
    private final ContactEventProducer contactEventProducer;
    private final AppProperties appProperties;

    /**
     * Performs a contact sync for the given user. Resolves hashed phone numbers to user IDs,
     * upserts matched contacts as forward+backward pairs, and saves unmatched contacts to the
     * phonebook for future auto-upgrade.
     *
     * @param userId  the user performing the sync
     * @param request the sync request containing contact items and optional sync token
     * @return response with matched contacts, unmatched count, and new sync token
     */
    @Transactional
    public SyncContactsResponse syncContacts(Long userId, SyncContactsRequest request) {
        String apiDomain = TenantContext.getTenantId();
        List<ContactItem> contacts = request.contacts();

        log.info("Starting contact sync for userId={} in domain='{}': {} contacts",
                userId, apiDomain, contacts.size());

        // 1. Collect all hashed phones
        List<String> allHashes = contacts.stream()
                .map(ContactItem::hashedPhone)
                .toList();

        // 2. Resolve hashes -> userIds via Redis
        Map<String, Long> resolvedMap = phoneHashCacheService.resolveHashes(apiDomain, allHashes);

        // 3. Split into matched and unmatched, process in batches
        List<MatchedContact> matchedContacts = new ArrayList<>();
        int unmatchedCount = 0;
        int batchSize = appProperties.getSync().getBatchSize();

        // Build lookup of existing forward contacts to determine isNew
        Set<Long> existingForwardIds = contactRepository
                .findActiveByUserId(userId, ContactProperties.IS_DELETED)
                .stream()
                .filter(c -> ContactProperties.has(c.getProperties(), ContactProperties.IS_FORWARD))
                .map(Contact::getContactUserId)
                .collect(Collectors.toSet());

        for (int i = 0; i < contacts.size(); i += batchSize) {
            List<ContactItem> batch = contacts.subList(i, Math.min(i + batchSize, contacts.size()));

            for (ContactItem item : batch) {
                Long contactUserId = resolvedMap.get(item.hashedPhone());

                if (contactUserId != null) {
                    // Skip self-contacts
                    if (contactUserId.equals(userId)) {
                        continue;
                    }

                    // 4a. Upsert forward entry: (userId, contactUserId, name, FORWARD_MATCHED)
                    contactRepository.upsertContact(userId, contactUserId,
                            item.name(), ContactProperties.FORWARD_MATCHED);

                    // 4b. Upsert backward entry: (contactUserId, userId, null, BACKWARD_MATCHED)
                    contactRepository.upsertContact(contactUserId, userId,
                            null, ContactProperties.BACKWARD_MATCHED);

                    boolean isNew = !existingForwardIds.contains(contactUserId);
                    matchedContacts.add(new MatchedContact(contactUserId, item.name(), isNew));

                    // Publish event for new contacts
                    if (isNew) {
                        contactEventProducer.publishContactEvent(apiDomain, ContactEvent.builder()
                                .apiDomain(apiDomain)
                                .type("CONTACT_ADDED")
                                .userId(userId)
                                .contactUserId(contactUserId)
                                .properties(ContactProperties.FORWARD_MATCHED)
                                .timestamp(Instant.now())
                                .build());
                    }
                } else {
                    // 5. Unmatched: save to phonebook for future auto-upgrade
                    userPhonebookRepository.upsertPhonebook(userId, item.hashedPhone(), item.name());
                    unmatchedCount++;
                }
            }
        }

        String syncToken = SyncTokenUtil.now();

        log.info("Contact sync completed for userId={}: matched={}, unmatched={}, syncToken={}",
                userId, matchedContacts.size(), unmatchedCount, syncToken);

        return new SyncContactsResponse(matchedContacts, unmatchedCount, syncToken);
    }

    /**
     * Returns contacts that have been added or removed since the given sync token.
     *
     * @param userId    the user to query
     * @param syncToken base64-encoded timestamp from a previous sync
     * @return response with added, removed lists and a new sync token
     */
    @Transactional(readOnly = true)
    public ContactUpdateResponse getUpdates(Long userId, String syncToken) {
        Instant since = SyncTokenUtil.decode(syncToken);

        log.debug("Fetching updates for userId={} since {}", userId, since);

        // Pass deletedBit=0 so the filter (properties & 0) = 0 is always true,
        // returning ALL updated contacts including soft-deleted ones
        List<Contact> updatedContacts = contactRepository.findUpdatedSince(userId, since, 0);

        List<ContactChange> added = new ArrayList<>();
        List<ContactChange> removed = new ArrayList<>();

        for (Contact c : updatedContacts) {
            if (ContactProperties.has(c.getProperties(), ContactProperties.IS_DELETED)) {
                removed.add(new ContactChange(c.getContactUserId(), c.getContactName()));
            } else {
                added.add(new ContactChange(c.getContactUserId(), c.getContactName()));
            }
        }

        String newSyncToken = SyncTokenUtil.now();

        log.debug("Updates for userId={}: added={}, removed={}", userId, added.size(), removed.size());

        return new ContactUpdateResponse(added, removed, newSyncToken);
    }

    /**
     * Soft-deletes all forward contact entries for a user by setting the IS_DELETED bit.
     *
     * @param userId the user whose contacts to delete
     */
    @Transactional
    public void deleteAllContacts(Long userId) {
        log.info("Soft-deleting all forward contacts for userId={}", userId);

        int count = contactRepository.softDeleteForwardEntries(userId, ContactProperties.IS_DELETED);

        String apiDomain = TenantContext.getTenantId();
        contactEventProducer.publishContactEvent(apiDomain, ContactEvent.builder()
                .apiDomain(apiDomain)
                .type("CONTACT_REMOVED")
                .userId(userId)
                .contactUserId(null)
                .properties(ContactProperties.IS_DELETED)
                .timestamp(Instant.now())
                .build());

        log.info("Soft-deleted {} forward contacts for userId={}", count, userId);
    }

    // ─────────────────────────────────────────────────────────────────
    //  New core CRUD APIs (list / add single / remove single / reverse)
    // ─────────────────────────────────────────────────────────────────

    private static final int MAX_PAGE_SIZE = 500;
    private static final int DEFAULT_PAGE_SIZE = 100;

    /**
     * Returns a paginated list of the user's active forward contacts.
     * Ordered by contact_name (nulls last), then contactUserId for stable pagination.
     *
     * @param userId the caller
     * @param page   zero-based page index (negative values clamped to 0)
     * @param size   page size (clamped to [1, {@value #MAX_PAGE_SIZE}])
     */
    @Transactional(readOnly = true)
    public ContactListResponse getMyContacts(Long userId, int page, int size) {
        int p = Math.max(0, page);
        int s = clampPageSize(size);
        int offset = p * s;

        List<Contact> rows = contactRepository.findForwardContactsPage(
                userId, ContactProperties.IS_DELETED, s, offset);
        long total = contactRepository.countForwardContacts(userId, ContactProperties.IS_DELETED);

        List<ContactEntry> entries = rows.stream()
                .map(c -> new ContactEntry(
                        c.getContactUserId(),
                        c.getContactName(),
                        ContactProperties.has(c.getProperties(), ContactProperties.IS_FAVOURITE),
                        ContactProperties.has(c.getProperties(), ContactProperties.IS_MUTED),
                        ContactProperties.has(c.getProperties(), ContactProperties.IS_BLOCKED)
                ))
                .toList();

        log.debug("getMyContacts userId={} page={} size={} returned={} total={}",
                userId, p, s, entries.size(), total);

        return new ContactListResponse(entries, p, s, total, SyncTokenUtil.now());
    }

    /**
     * Adds a single contact. If the hashedPhone resolves to a registered user, creates the
     * forward + backward pair and publishes a CONTACT_ADDED event; otherwise saves to the
     * phonebook for future auto-upgrade when that phone eventually registers.
     * Idempotent — re-adding an existing contact returns the same response without side effects.
     */
    @Transactional
    public AddContactResponse addContact(Long userId, AddContactRequest request) {
        String apiDomain = TenantContext.getTenantId();
        log.info("Add contact for userId={} in domain='{}'", userId, apiDomain);

        Map<String, Long> resolved = phoneHashCacheService.resolveHashes(
                apiDomain, Collections.singletonList(request.hashedPhone()));
        Long contactUserId = resolved.get(request.hashedPhone());

        // Unmatched — save to phonebook for future upgrade
        if (contactUserId == null) {
            userPhonebookRepository.upsertPhonebook(userId, request.hashedPhone(), request.name());
            log.info("Add contact: unmatched phone stored in phonebook for userId={}", userId);
            return new AddContactResponse(false, null, request.name(), SyncTokenUtil.now());
        }

        // Reject self-adds
        if (contactUserId.equals(userId)) {
            log.warn("Add contact: refusing self-add for userId={}", userId);
            return new AddContactResponse(false, null, request.name(), SyncTokenUtil.now());
        }

        boolean alreadyExists = !contactRepository.findForwardContact(userId, contactUserId).isEmpty();

        contactRepository.upsertContact(userId, contactUserId, request.name(),
                ContactProperties.FORWARD_MATCHED);
        contactRepository.upsertContact(contactUserId, userId, null,
                ContactProperties.BACKWARD_MATCHED);

        if (!alreadyExists) {
            contactEventProducer.publishContactEvent(apiDomain, ContactEvent.builder()
                    .apiDomain(apiDomain)
                    .type("CONTACT_ADDED")
                    .userId(userId)
                    .contactUserId(contactUserId)
                    .properties(ContactProperties.FORWARD_MATCHED)
                    .timestamp(Instant.now())
                    .build());
        }

        log.info("Add contact completed: userId={} -> contactUserId={} (new={})",
                userId, contactUserId, !alreadyExists);

        return new AddContactResponse(true, contactUserId, request.name(), SyncTokenUtil.now());
    }

    /**
     * Soft-deletes a single forward contact. Leaves the matching backward row intact so the
     * other user can still see they previously had a relationship. Publishes CONTACT_REMOVED.
     *
     * @return true if a row was soft-deleted, false if there was nothing to delete
     */
    @Transactional
    public boolean removeContact(Long userId, Long contactUserId) {
        String apiDomain = TenantContext.getTenantId();
        log.info("Remove contact: userId={} -> contactUserId={}", userId, contactUserId);

        int updated = contactRepository.softDeleteForwardContact(
                userId, contactUserId, ContactProperties.IS_DELETED);

        if (updated == 0) {
            log.info("Remove contact: no active forward row for userId={} -> contactUserId={}",
                    userId, contactUserId);
            return false;
        }

        contactEventProducer.publishContactEvent(apiDomain, ContactEvent.builder()
                .apiDomain(apiDomain)
                .type("CONTACT_REMOVED")
                .userId(userId)
                .contactUserId(contactUserId)
                .properties(ContactProperties.IS_DELETED)
                .timestamp(Instant.now())
                .build());

        return true;
    }

    /**
     * Returns a paginated list of users who have added the caller — i.e. the caller's
     * backward entries, filtered to exclude entries the caller has hidden/blocked/deleted
     * on their own side. Also flags which of those reverse relationships are mutual
     * (caller has already added them back as a forward contact).
     */
    @Transactional(readOnly = true)
    public ReverseLookupResponse getReverseContacts(Long userId, int page, int size) {
        int p = Math.max(0, page);
        int s = clampPageSize(size);
        int offset = p * s;

        int excludeMask = ContactProperties.HIDE_PROFILE
                | ContactProperties.IS_BLOCKED
                | ContactProperties.IS_DELETED;

        List<Contact> rows = contactRepository.findBackwardEntriesPage(userId, excludeMask, s, offset);
        long total = contactRepository.countBackwardEntries(userId, excludeMask);

        // Build mutual set: which of these reverse users have I also added as a forward contact?
        Set<Long> forwardContactIds = contactRepository
                .findActiveByUserId(userId, ContactProperties.IS_DELETED)
                .stream()
                .filter(c -> ContactProperties.has(c.getProperties(), ContactProperties.IS_FORWARD))
                .map(Contact::getContactUserId)
                .collect(Collectors.toSet());

        List<ReverseContact> entries = rows.stream()
                .map(c -> new ReverseContact(
                        c.getContactUserId(),
                        forwardContactIds.contains(c.getContactUserId()),
                        c.getUpdatedAt()))
                .toList();

        log.debug("getReverseContacts userId={} page={} size={} returned={} total={}",
                userId, p, s, entries.size(), total);

        return new ReverseLookupResponse(entries, p, s, total);
    }

    private int clampPageSize(int size) {
        if (size <= 0) return DEFAULT_PAGE_SIZE;
        return Math.min(size, MAX_PAGE_SIZE);
    }
}
