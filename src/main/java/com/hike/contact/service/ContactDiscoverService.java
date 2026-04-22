package com.hike.contact.service;

import com.hike.contact.constants.ContactProperties;
import com.hike.contact.dto.response.DiscoverResponse;
import com.hike.contact.dto.response.Suggestion;
import com.hike.contact.tenant.entity.Contact;
import com.hike.contact.tenant.repository.ContactRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class ContactDiscoverService {

    private final ContactRepository contactRepository;

    /**
     * Discovers contact suggestions for a user. Returns backward entries
     * (people who added the user) that the user has not yet added, excluding
     * hidden/blocked/deleted contacts.
     *
     * @param userId the user requesting discovery
     * @return response containing suggested contacts with reasons
     */
    @Transactional(readOnly = true)
    public DiscoverResponse discoverContacts(Long userId) {
        log.debug("Discovering contacts for userId={}", userId);

        // 1. Find backward entries (people who added me), excluding HIDE_PROFILE, IS_BLOCKED, IS_DELETED
        int excludeMask = ContactProperties.HIDE_PROFILE
                | ContactProperties.IS_BLOCKED
                | ContactProperties.IS_DELETED;

        List<Contact> backwardEntries = contactRepository.findBackwardEntries(userId, excludeMask);

        // 2. Get set of users already in my forward contacts (active only)
        Set<Long> forwardContactIds = contactRepository
                .findActiveByUserId(userId, ContactProperties.IS_DELETED)
                .stream()
                .filter(c -> ContactProperties.has(c.getProperties(), ContactProperties.IS_FORWARD))
                .map(Contact::getContactUserId)
                .collect(Collectors.toSet());

        // 3. Filter out users already added as forward contacts
        List<Suggestion> suggestions = backwardEntries.stream()
                .map(Contact::getContactUserId)
                .filter(contactUserId -> !forwardContactIds.contains(contactUserId))
                .distinct()
                .map(contactUserId -> new Suggestion(contactUserId, "ADDED_YOU"))
                .toList();

        log.debug("Discovered {} suggestions for userId={}", suggestions.size(), userId);

        return new DiscoverResponse(suggestions);
    }
}
