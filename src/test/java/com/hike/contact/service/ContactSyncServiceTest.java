package com.hike.contact.service;

import com.hike.contact.config.AppProperties;
import com.hike.contact.constants.ContactProperties;
import com.hike.contact.dto.request.ContactItem;
import com.hike.contact.dto.request.SyncContactsRequest;
import com.hike.contact.dto.response.SyncContactsResponse;
import com.hike.contact.kafka.producer.ContactEventProducer;
import com.hike.contact.tenant.context.TenantContext;
import com.hike.contact.tenant.repository.ContactRepository;
import com.hike.contact.tenant.repository.UserPhonebookRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ContactSyncServiceTest {

    @Mock
    private ContactRepository contactRepository;

    @Mock
    private UserPhonebookRepository userPhonebookRepository;

    @Mock
    private PhoneHashCacheService phoneHashCacheService;

    @Mock
    private ContactEventProducer contactEventProducer;

    @Mock
    private AppProperties appProperties;

    @InjectMocks
    private ContactSyncService contactSyncService;

    private static final Long USER_ID = 100L;
    private static final Long CONTACT_USER_ID = 200L;
    private static final String API_DOMAIN = "test.hike.com";

    @BeforeEach
    void setUp() {
        TenantContext.setTenantId(API_DOMAIN);

        AppProperties.Sync syncConfig = new AppProperties.Sync();
        syncConfig.setBatchSize(500);
        lenient().when(appProperties.getSync()).thenReturn(syncConfig);
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void syncContactsShouldUpsertForwardAndBackwardForMatchedContact() {
        // Arrange
        String matchedHash = "hash_matched";
        String unmatchedHash = "hash_unmatched";

        List<ContactItem> items = List.of(
                new ContactItem(matchedHash, "Alice"),
                new ContactItem(unmatchedHash, "Bob")
        );
        SyncContactsRequest request = new SyncContactsRequest(items, null);

        when(phoneHashCacheService.resolveHashes(eq(API_DOMAIN), anyList()))
                .thenReturn(Map.of(matchedHash, CONTACT_USER_ID));
        when(contactRepository.findActiveByUserId(eq(USER_ID), eq(ContactProperties.IS_DELETED)))
                .thenReturn(Collections.emptyList());

        // Act
        SyncContactsResponse response = contactSyncService.syncContacts(USER_ID, request);

        // Assert
        assertNotNull(response);
        assertEquals(1, response.matched().size());
        assertEquals(1, response.unmatchedCount());
        assertNotNull(response.syncToken());

        // Verify forward entry upserted
        verify(contactRepository).upsertContact(
                eq(USER_ID), eq(CONTACT_USER_ID), eq("Alice"), eq(ContactProperties.FORWARD_MATCHED));

        // Verify backward entry upserted
        verify(contactRepository).upsertContact(
                eq(CONTACT_USER_ID), eq(USER_ID), isNull(), eq(ContactProperties.BACKWARD_MATCHED));

        // Verify unmatched saved to phonebook
        verify(userPhonebookRepository).upsertPhonebook(eq(USER_ID), eq(unmatchedHash), eq("Bob"));

        // Verify contact event published for new contact
        verify(contactEventProducer).publishContactEvent(eq(API_DOMAIN), argThat(event ->
                "CONTACT_ADDED".equals(event.getType())
                        && USER_ID.equals(event.getUserId())
                        && CONTACT_USER_ID.equals(event.getContactUserId())));
    }

    @Test
    void syncContactsShouldSkipSelfContact() {
        // Arrange
        String selfHash = "hash_self";
        List<ContactItem> items = List.of(new ContactItem(selfHash, "Me"));
        SyncContactsRequest request = new SyncContactsRequest(items, null);

        when(phoneHashCacheService.resolveHashes(eq(API_DOMAIN), anyList()))
                .thenReturn(Map.of(selfHash, USER_ID));
        when(contactRepository.findActiveByUserId(eq(USER_ID), eq(ContactProperties.IS_DELETED)))
                .thenReturn(Collections.emptyList());

        // Act
        SyncContactsResponse response = contactSyncService.syncContacts(USER_ID, request);

        // Assert
        assertEquals(0, response.matched().size());
        verify(contactRepository, never()).upsertContact(anyLong(), anyLong(), anyString(), anyInt());
    }

    @Test
    void deleteAllContactsShouldSoftDeleteForwardEntries() {
        // Arrange
        when(contactRepository.softDeleteForwardEntries(eq(USER_ID), eq(ContactProperties.IS_DELETED)))
                .thenReturn(5);

        // Act
        contactSyncService.deleteAllContacts(USER_ID);

        // Assert
        verify(contactRepository).softDeleteForwardEntries(USER_ID, ContactProperties.IS_DELETED);
        verify(contactEventProducer).publishContactEvent(eq(API_DOMAIN), argThat(event ->
                "CONTACT_REMOVED".equals(event.getType())
                        && USER_ID.equals(event.getUserId())
                        && event.getContactUserId() == null));
    }

    @Test
    void syncContactsShouldHandleAllUnmatched() {
        // Arrange
        List<ContactItem> items = List.of(
                new ContactItem("hash1", "A"),
                new ContactItem("hash2", "B")
        );
        SyncContactsRequest request = new SyncContactsRequest(items, null);

        when(phoneHashCacheService.resolveHashes(eq(API_DOMAIN), anyList()))
                .thenReturn(Collections.emptyMap());
        when(contactRepository.findActiveByUserId(eq(USER_ID), eq(ContactProperties.IS_DELETED)))
                .thenReturn(Collections.emptyList());

        // Act
        SyncContactsResponse response = contactSyncService.syncContacts(USER_ID, request);

        // Assert
        assertEquals(0, response.matched().size());
        assertEquals(2, response.unmatchedCount());
        verify(userPhonebookRepository, times(2)).upsertPhonebook(eq(USER_ID), anyString(), anyString());
        verify(contactRepository, never()).upsertContact(anyLong(), anyLong(), anyString(), anyInt());
    }
}
