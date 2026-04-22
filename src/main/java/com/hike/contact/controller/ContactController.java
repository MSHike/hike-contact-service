package com.hike.contact.controller;

import com.hike.contact.config.AppProperties;
import com.hike.contact.dto.request.AddContactRequest;
import com.hike.contact.dto.request.ResolveRequest;
import com.hike.contact.dto.request.SyncContactsRequest;
import com.hike.contact.dto.response.AddContactResponse;
import com.hike.contact.dto.response.ContactListResponse;
import com.hike.contact.dto.response.ContactUpdateResponse;
import com.hike.contact.dto.response.DiscoverResponse;
import com.hike.contact.dto.response.ResolveResponse;
import com.hike.contact.dto.response.ResolvedPhone;
import com.hike.contact.dto.response.ReverseLookupResponse;
import com.hike.contact.dto.response.SyncContactsResponse;
import com.hike.contact.dto.response.UploadResponse;
import com.hike.contact.service.ContactDiscoverService;
import com.hike.contact.service.ContactSyncService;
import com.hike.contact.service.PhoneHashCacheService;
import com.hike.contact.tenant.context.TenantContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@RestController
@RequestMapping("/v1/contacts")
@Validated
@RequiredArgsConstructor
@Tag(name = "Contacts", description = "Contact sync, discovery, and resolution endpoints")
public class ContactController {

    private final ContactSyncService contactSyncService;
    private final ContactDiscoverService contactDiscoverService;
    private final PhoneHashCacheService phoneHashCacheService;
    private final AppProperties appProperties;

    @PostMapping("/sync")
    @Operation(summary = "Sync contacts", description = "Syncs the user's contact list by resolving hashed phone numbers and creating matched contact pairs")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Sync completed successfully"),
            @ApiResponse(responseCode = "400", description = "Invalid request")
    })
    public ResponseEntity<SyncContactsResponse> syncContacts(
            @RequestHeader("X-User-Id") Long userId,
            @Valid @RequestBody SyncContactsRequest request) {
        log.info("POST /v1/contacts/sync - userId={}, contacts={}", userId, request.contacts().size());
        SyncContactsResponse response = contactSyncService.syncContacts(userId, request);
        return ResponseEntity.ok(response);
    }

    @GetMapping("/updates")
    @Operation(summary = "Get contact updates", description = "Returns contacts added or removed since the given sync token")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Updates retrieved successfully"),
            @ApiResponse(responseCode = "400", description = "Invalid sync token")
    })
    public ResponseEntity<ContactUpdateResponse> getUpdates(
            @RequestHeader("X-User-Id") Long userId,
            @RequestParam String since) {
        log.info("GET /v1/contacts/updates - userId={}, since={}", userId, since);
        ContactUpdateResponse response = contactSyncService.getUpdates(userId, since);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/resolve")
    @Operation(summary = "Resolve phone hashes", description = "Resolves a list of hashed phone numbers to user IDs via Redis cache")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Phone hashes resolved"),
            @ApiResponse(responseCode = "400", description = "Invalid request")
    })
    public ResponseEntity<ResolveResponse> resolvePhones(
            @Valid @RequestBody ResolveRequest request) {
        String apiDomain = TenantContext.getTenantId();
        log.info("POST /v1/contacts/resolve - domain='{}', hashes={}", apiDomain, request.hashedPhones().size());

        Map<String, Long> resolved = phoneHashCacheService.resolveHashes(apiDomain, request.hashedPhones());

        List<ResolvedPhone> results = resolved.entrySet().stream()
                .map(e -> new ResolvedPhone(e.getKey(), e.getValue()))
                .toList();

        return ResponseEntity.ok(new ResolveResponse(results));
    }

    @GetMapping("/discover")
    @Operation(summary = "Discover contacts", description = "Returns contact suggestions — people who added the user but the user hasn't added back")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Suggestions retrieved")
    })
    public ResponseEntity<DiscoverResponse> discover(
            @RequestHeader("X-User-Id") Long userId) {
        log.info("GET /v1/contacts/discover - userId={}", userId);
        DiscoverResponse response = contactDiscoverService.discoverContacts(userId);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/upload")
    @Operation(summary = "Upload contacts (async)", description = "Accepts a large contact list for async processing. Returns 202 if above async threshold, otherwise processes synchronously.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Contacts processed synchronously"),
            @ApiResponse(responseCode = "202", description = "Contacts queued for async processing")
    })
    public ResponseEntity<?> uploadContacts(
            @RequestHeader("X-User-Id") Long userId,
            @Valid @RequestBody SyncContactsRequest request) {
        int contactCount = request.contacts().size();
        log.info("POST /v1/contacts/upload - userId={}, contacts={}", userId, contactCount);

        if (contactCount > appProperties.getSync().getAsyncThreshold()) {
            // Async path: return 202 with job reference
            // TODO: full async implementation with background processing
            String jobId = UUID.randomUUID().toString();
            log.info("Contacts above async threshold ({}>{}) for userId={}, jobId={}",
                    contactCount, appProperties.getSync().getAsyncThreshold(), userId, jobId);
            return ResponseEntity.status(HttpStatus.ACCEPTED)
                    .body(new UploadResponse(jobId, "QUEUED"));
        }

        // Synchronous path for smaller uploads
        SyncContactsResponse response = contactSyncService.syncContacts(userId, request);
        return ResponseEntity.ok(response);
    }

    @DeleteMapping("/sync")
    @Operation(summary = "Delete all contacts", description = "Soft-deletes all forward contact entries for the user")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Contacts deleted"),
    })
    public ResponseEntity<Void> deleteAllContacts(
            @RequestHeader("X-User-Id") Long userId) {
        log.info("DELETE /v1/contacts/sync - userId={}", userId);
        contactSyncService.deleteAllContacts(userId);
        return ResponseEntity.noContent().build();
    }

    // ─────────────────────────────────────────────────────────────────
    //  Core CRUD
    // ─────────────────────────────────────────────────────────────────

    @GetMapping
    @Operation(summary = "Get my contacts",
            description = "Paginated list of the user's active forward contacts, ordered by name")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Contact list retrieved")
    })
    public ResponseEntity<ContactListResponse> getMyContacts(
            @RequestHeader("X-User-Id") Long userId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "100") int size) {
        log.info("GET /v1/contacts - userId={}, page={}, size={}", userId, page, size);
        ContactListResponse response = contactSyncService.getMyContacts(userId, page, size);
        return ResponseEntity.ok(response);
    }

    @PostMapping
    @Operation(summary = "Add a contact",
            description = "Adds a single contact. Creates a forward+backward pair if the phone hash "
                    + "resolves to a registered user; otherwise stores in the phonebook for future auto-upgrade.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Contact added or saved for future upgrade"),
            @ApiResponse(responseCode = "400", description = "Invalid request")
    })
    public ResponseEntity<AddContactResponse> addContact(
            @RequestHeader("X-User-Id") Long userId,
            @Valid @RequestBody AddContactRequest request) {
        log.info("POST /v1/contacts - userId={}", userId);
        AddContactResponse response = contactSyncService.addContact(userId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @DeleteMapping
    @Operation(summary = "Remove a contact",
            description = "Soft-deletes a single forward contact by contactUserId. "
                    + "Returns 204 when a row was deleted, 404 when the caller has no such contact.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Contact removed"),
            @ApiResponse(responseCode = "404", description = "Contact not found")
    })
    public ResponseEntity<Void> removeContact(
            @RequestHeader("X-User-Id") Long userId,
            @RequestParam Long contactUserId) {
        log.info("DELETE /v1/contacts - userId={}, contactUserId={}", userId, contactUserId);
        boolean deleted = contactSyncService.removeContact(userId, contactUserId);
        return deleted ? ResponseEntity.noContent().build() : ResponseEntity.notFound().build();
    }

    @GetMapping("/reverse")
    @Operation(summary = "Reverse contact lookup",
            description = "Paginated list of users who have added the caller (minus hidden/blocked). "
                    + "Each entry flags whether the relationship is mutual.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Reverse list retrieved")
    })
    public ResponseEntity<ReverseLookupResponse> getReverseContacts(
            @RequestHeader("X-User-Id") Long userId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "100") int size) {
        log.info("GET /v1/contacts/reverse - userId={}, page={}, size={}", userId, page, size);
        ReverseLookupResponse response = contactSyncService.getReverseContacts(userId, page, size);
        return ResponseEntity.ok(response);
    }
}
