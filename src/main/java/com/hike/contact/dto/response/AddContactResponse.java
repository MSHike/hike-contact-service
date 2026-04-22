package com.hike.contact.dto.response;

/**
 * Response for POST /v1/contacts.
 *
 * @param matched       true if the hashedPhone resolved to an existing registered user
 * @param contactUserId the resolved user ID (null when matched=false — saved to phonebook for future auto-upgrade)
 * @param name          the name the caller stored for the contact (echoed back)
 * @param syncToken     new sync token caller can use for subsequent {@code GET /v1/contacts/updates}
 */
public record AddContactResponse(
        boolean matched,
        Long contactUserId,
        String name,
        String syncToken
) {}
