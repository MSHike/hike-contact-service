package com.hike.contact.kafka.event;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ContactEvent {

    private String apiDomain;

    /** Event type: CONTACT_ADDED, CONTACT_REMOVED, CONTACT_UPGRADED */
    private String type;

    private Long userId;
    private Long contactUserId;
    private int properties;
    private Instant timestamp;
}
