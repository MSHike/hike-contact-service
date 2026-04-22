package com.hike.contact.controller;

import com.hike.contact.config.AppProperties;
import com.hike.contact.dto.response.MatchedContact;
import com.hike.contact.dto.response.SyncContactsResponse;
import com.hike.contact.service.ContactDiscoverService;
import com.hike.contact.service.ContactSyncService;
import com.hike.contact.service.PhoneHashCacheService;
import com.hike.contact.tenant.context.TenantInterceptor;
import com.hike.contact.tenant.routing.TenantDataSourceManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.web.servlet.MockMvc;

import org.junit.jupiter.api.BeforeEach;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ContactController.class)
class ContactControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private ContactSyncService contactSyncService;

    @MockBean
    private ContactDiscoverService contactDiscoverService;

    @MockBean
    private PhoneHashCacheService phoneHashCacheService;

    @MockBean
    private AppProperties appProperties;

    @MockBean
    private TenantDataSourceManager tenantDataSourceManager;

    @MockBean
    private TenantInterceptor tenantInterceptor;

    @BeforeEach
    void setUp() throws Exception {
        // Interceptor mock must return true to let requests through
        when(tenantInterceptor.preHandle(any(), any(), any())).thenReturn(true);
    }

    @Test
    void syncContactsShouldReturn200WithValidRequest() throws Exception {
        SyncContactsResponse response = new SyncContactsResponse(
                List.of(new MatchedContact(200L, "Alice", true)),
                1,
                "dG9rZW4="
        );
        when(contactSyncService.syncContacts(eq(100L), any())).thenReturn(response);

        mockMvc.perform(post("/v1/contacts/sync")
                        .header("X-User-Id", "100")
                        .header("X-Api-Domain", "test.hike.com")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "contacts": [
                                    {"hashedPhone": "abc123", "name": "Alice"},
                                    {"hashedPhone": "def456", "name": "Bob"}
                                  ]
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.matched").isArray())
                .andExpect(jsonPath("$.syncToken").exists());
    }

    @Test
    void syncContactsShouldReturn400WhenMissingUserIdHeader() throws Exception {
        mockMvc.perform(post("/v1/contacts/sync")
                        .header("X-Api-Domain", "test.hike.com")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "contacts": [
                                    {"hashedPhone": "abc123", "name": "Alice"}
                                  ]
                                }
                                """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void deleteAllContactsShouldReturn204() throws Exception {
        doNothing().when(contactSyncService).deleteAllContacts(100L);

        mockMvc.perform(delete("/v1/contacts/sync")
                        .header("X-User-Id", "100")
                        .header("X-Api-Domain", "test.hike.com"))
                .andExpect(status().isNoContent());
    }

    @Test
    void syncContactsShouldReturn400ForEmptyContactsList() throws Exception {
        mockMvc.perform(post("/v1/contacts/sync")
                        .header("X-User-Id", "100")
                        .header("X-Api-Domain", "test.hike.com")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "contacts": []
                                }
                                """))
                .andExpect(status().isBadRequest());
    }
}
