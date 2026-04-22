# Contact Book Service — Engineering Design Document

**Version:** 2.0  
**Date:** April 12, 2026  
**Status:** Draft — For Engineering Review  
**Context:** Greenfield build. Existing `tm-backend-contact-service` used as reference only.

---

## 1. Context & Scope

We are building a **new messaging application** from scratch. The contact book service is a core backend microservice responsible for:

- Syncing a user's phone contacts with the server
- Maintaining a bidirectional contact graph
- Storing per-contact properties (muted, blocked, favourite, etc.)
- Serving contact lists, vCard profiles, and user search
- Supporting millions of users across multiple tenants

The existing `tm-backend-contact-service` has been audited. It has working patterns worth copying but significant scale problems that would require a full rewrite anyway. Since we are building fresh, we pick what's good and replace what isn't.

---

## 2. What We Are Keeping From the Existing Service

Only proven, non-problematic pieces.

| What | File / Pattern | Why Keep |
|------|---------------|----------|
| Multi-tenant routing concept | `@SwitchDataSource` AOP + `AbstractRoutingDataSourceImpl` | Sound design, just needs a clean reimplementation |
| GCP Secret Manager loading | `EnvInitializer.java` | Works perfectly, copy as-is |
| AES-256-CBC field encryption | Encryption scheme in `VcardSearchRepo` | Security requirement, keep the scheme |
| REST API surface | All controller endpoint signatures | Client teams expect these contracts |
| Docker / Helm CI-CD pipeline | `.github/workflows/cd.yml`, `Dockerfile`, `charts/` | Production-tested, no reason to change |
| Redis distributed locking | `RosterUserAsyncService` Redisson pattern | Correct approach, fix the missing lock timeout |
| DTO shapes | `ContactReqNewDto`, `LiveContactsResponseDto`, etc. | Keep for client compatibility |

---

## 3. What We Are Replacing & Why

| Current | Replacement | Reason |
|---------|------------|--------|
| Java 17 + Spring Boot 3.1 | **Java 21 + Spring Boot 3.3** | Virtual threads — 1M concurrent connections, no thread pool tuning |
| MySQL AES_DECRYPT in SQL | **App-layer decryption + hash index** | SQL decryption can't use indexes → full table scans at scale |
| `ConcurrentHashMap` DataStore | **Redis-backed distributed cache** | Per-instance map breaks multi-pod deployments |
| RabbitMQ | **Apache Kafka** | At millions of users, contact events fan out to many downstream services (chat, notifications, presence). Kafka's consumer groups and message retention handle this; RabbitMQ does not. |
| 5 scattered flag tables | **Single `contacts` table + bitmask** | See Section 5 |
| MySQL AES_DECRYPT in SQL | **App-layer decryption + SHA-256 hash index** | SQL decryption can't use indexes → full table scans at scale. Hash column enables O(log n) indexed lookup. |
| No read scaling | **MySQL 8.0 primary + read replicas per tenant** | Writes → primary. Contact list reads, vCard reads → replicas. Simple, well-understood. |
| `parallelStream()` on DB ops | **Virtual threads + bounded executors** | Global ForkJoinPool contention at scale |
| Static in-memory caches | **Redis with explicit TTL** | Memory leaks, no cross-instance sharing |

---

## 4. Recommended Technology Stack

| Layer | Choice | Rationale |
|-------|--------|-----------|
| **Language** | Java 21 | Virtual threads (Project Loom) ship with JDK 21. Handle 1M+ concurrent requests on 3–4 pods without tuning thread pools. Team already knows Java. |
| **Framework** | Spring Boot 3.3 | First Spring version with full virtual thread support via `spring.threads.virtual.enabled=true`. Familiar to team. |
| **Primary DB** | **MySQL 8.0.13+** | Required. Supports functional indexes (needed for bitmask unique constraint), `KEY` partitioning by tenant, `ON DUPLICATE KEY UPDATE` for upserts, `FULLTEXT` indexes for contact name search, and JSON column type for connection configs. **Minimum version: 8.0.13.** |
| **DB Scaling** | 1 primary + 2 read replicas per tenant | Writes → primary. Contact list reads, vCard reads → replicas. Use Spring's `@Transactional(readOnly=true)` + routing aspect to direct reads to replica. |
| **Cache** | Redis 7 Cluster | Distributed config cache, mobile→username lookup cache, Redisson for distributed locks. |
| **Message Queue** | Apache Kafka | Contact events (add/block/delete) consumed by multiple downstream services independently. Kafka consumer groups, message retention, and replay are essential at scale. RabbitMQ is a task queue — not the right fit here. |
| **Search** | MySQL FULLTEXT index (v1) → Elasticsearch (v2) | MySQL `FULLTEXT` on `contact_name` covers contact name search for v1. Add Elasticsearch when cross-tenant search or fuzzy matching is needed. Don't over-engineer v1. |
| **Secrets** | GCP Secret Manager | Keep exactly as-is from existing service. |
| **Infra** | GKE + Helm + GCP Artifact Registry | Keep exactly as-is from existing service. |
| **Observability** | Micrometer → Prometheus → Grafana | Standard. Add OpenTelemetry traces from day 1 — much harder to retrofit. |
| **API** | REST + JSON | Keep existing contract. gRPC is faster service-to-service but adds client complexity. Re-evaluate after launch. |

### On Kafka vs RabbitMQ

This is the most impactful technology swap. Here is the reasoning:

```
Current (RabbitMQ):
  Contact Sync ──▶ api_data queue ──▶ [single consumer]

Problem: When a contact is added/blocked/deleted, multiple services need to know:
  - Chat Service     (update conversation list)
  - Notification Svc (suppress/allow notifications)
  - Presence Service (show/hide online status)
  - Analytics        (contact graph metrics)

With RabbitMQ:
  - Need 4 separate queues OR complex fan-out exchange config
  - No message replay (new service deployment misses historical events)
  - Queue depth spikes cause message loss under backpressure

With Kafka:
  Contact Sync ──▶ contact-events topic
                        ├──▶ chat-service (consumer group: chat)
                        ├──▶ notification-service (consumer group: notif)
                        ├──▶ presence-service (consumer group: presence)
                        └──▶ analytics (consumer group: analytics)
  
  Each consumer reads independently, at its own pace.
  New service deployed → replay from any offset to catch up.
  Zero message loss under backpressure (Kafka holds messages on disk).
```

---

## 5. Core Schema Design

### 5.1 Key Architectural Decisions

**Decision 1 — Bidirectional Storage**  
Every contact relationship produces **two rows**: one for each direction. This eliminates reverse-lookup JOINs entirely.

```
Alice adds Bob →

  Row 1:  owner=alice,  contact=bob,   properties = IS_FORWARD | IS_CHAT_USER | IS_SYNCED
  Row 2:  owner=bob,    contact=alice, properties = IS_CHAT_USER   ← auto-created, backward
```

**Decision 2 — Bitmask Properties**  
A single `INT` column stores all boolean flags. 32 bits = 32 properties. No schema migration needed to add a new feature flag — just use a reserved bit.

```
properties = 0b 00000000 00000000 00000000 00000111
                                                 ^^^
                                         IS_FORWARD = 1 ┘
                                        IS_CHAT_USER = 1 ┘
                                    CONTACT_PERMISSION = 1 ┘
```

### 5.2 Bitmask — Full 32-Bit Definition

```
Bit  Value       Constant                Description
───────────────────────────────────────────────────────────────────────────
  0          1   IS_FORWARD              1 = I added this contact
                                         0 = They added me (backward row)
  1          2   IS_CHAT_USER            Contact is a registered app user
  2          4   CONTACT_PERMISSION      Contact granted permission to sync contacts
  3          8   IS_MUTED                Conversation muted
  4         16   IS_BLOCKED              I have blocked this contact
  5         32   IS_ADMIN_BLOCKED        Platform admin has blocked this contact
  6         64   IS_FAVOURITE            Starred / pinned as favourite
  7        128   IS_ARCHIVED             Chat archived
  8        256   SEEN_RECEIPT            Read receipts enabled for this contact
  9        512   HIDE_PROFILE            Contact has hidden their profile from me
 10       1024   IS_DELETED              Soft-deleted (kept for audit, invisible to user)
 11       2048   IS_SYNCED               Contact originated from phone book sync
 12       4096   NOTIFICATION_MUTED      Push notifications silenced
 13       8192   MEDIA_AUTO_DOWNLOAD     Auto-download media from this contact
 14      16384   E2E_ENABLED             End-to-end encryption active
 15      32768   DO_NOT_DISTURB          DND active for this contact
 16      65536   IS_VERIFIED             Identity verified (blue tick)
 17     131072   PIN_TO_TOP              Pinned to top of list
 18     262144   CUSTOM_RINGTONE         Custom notification sound set
 19     524288   LIVE_LOCATION_SHARING   Live location share active
 20    1048576   BIRTHDAY_REMINDER       Birthday reminder enabled
 21    2097152   AUTO_ACCEPT_CALLS       Auto-accept calls from this contact
 ──  22–30 ──   RESERVED                Available for future features, no migration needed
 31  2147483648  IS_ENTERPRISE_USER      From enterprise directory
───────────────────────────────────────────────────────────────────────────
```

### 5.3 `contacts` Table DDL (MySQL 8.0.13+)

```sql
CREATE TABLE contacts (
    id                  BIGINT          NOT NULL AUTO_INCREMENT,

    -- Tenant & ownership
    license_key         VARCHAR(255)    NOT NULL,
    owner_username      VARCHAR(255)    NOT NULL,
    owner_user_id       VARCHAR(36),

    -- Contact identity
    contact_username    VARCHAR(255)    DEFAULT NULL,           -- NULL if contact not yet on app
    contact_user_id     VARCHAR(36)     DEFAULT NULL,
    contact_name        VARCHAR(255)    DEFAULT NULL,           -- Display name from phone book
    mobile_encrypted    VARBINARY(512)  DEFAULT NULL,           -- AES-256-CBC encrypted bytes
    mobile_hash         CHAR(64)        NOT NULL,               -- SHA-256(normalise(mobile))

    -- ★ All boolean flags in one column
    properties          INT UNSIGNED    NOT NULL DEFAULT 0,

    -- Generated column — extracts IS_FORWARD bit for use in unique key & index
    -- MySQL requires an indexed expression to be a stored generated column
    is_forward          TINYINT UNSIGNED GENERATED ALWAYS AS (properties & 1) STORED,

    -- Timestamps
    created_at          DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at          DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
                                        ON UPDATE CURRENT_TIMESTAMP(3),
    synced_at           DATETIME(3)     DEFAULT NULL,

    PRIMARY KEY (id),

    -- One row per direction per contact pair
    -- is_forward (generated) distinguishes forward (1) from backward (0)
    UNIQUE KEY uq_contact_pair (owner_username, mobile_hash, license_key, is_forward),

    -- Performance indexes
    INDEX idx_owner             (owner_username, license_key),
    INDEX idx_contact           (contact_username, license_key),
    INDEX idx_mobile_hash       (mobile_hash, license_key),
    INDEX idx_owner_is_forward  (owner_username, is_forward, license_key),
    INDEX idx_updated           (updated_at),

    -- Full-text search on contact name (v1 search — no Elasticsearch needed yet)
    FULLTEXT INDEX ft_contact_name (contact_name)

) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_unicode_ci
  PARTITION BY KEY (license_key)          -- MySQL KEY partitioning works on VARCHAR
  PARTITIONS 8;                           -- 8 shards; tune up as tenant count grows
```

> **Why `is_forward` as a generated column?**  
> MySQL does not allow raw expressions like `(properties & 1)` directly inside `UNIQUE KEY` or `INDEX` declarations (unlike PostgreSQL). The workaround is a `STORED` generated column, which MySQL 8.0 computes on every INSERT/UPDATE and stores physically — making it fully indexable with zero application overhead.

> **Why `PARTITION BY KEY (license_key)`?**  
> MySQL `KEY` partitioning hashes the column internally (works on `VARCHAR`). Each tenant's rows land in a predictable partition, keeping per-tenant queries within a single partition shard. Use `EXPLAIN PARTITIONS` to verify partition pruning.

### 5.4 Schema Comparison

| | **v1 (Existing)** | **v2 (New)** |
|--|--|--|
| Tables for one contact's full state | 5 | **1** |
| JOINs to read contact state | 3–5 | **0** |
| Reverse lookup ("who added me?") | Full table scan | Index lookup on `contact_username` |
| Adding a new flag | ALTER TABLE migration | **Use a reserved bit — zero migration** |
| Filtering muted contacts | JOIN `muted_chats` | `WHERE (properties & 8) = 8` |
| Rows written per contact add | 2–4 rows across tables | **2 rows, 1 table** |

---

## 6. ContactProperties Utility Class

```java
public final class ContactProperties {

    // ── Bit constants ────────────────────────────────────────────
    public static final int IS_FORWARD              = 1 << 0;
    public static final int IS_CHAT_USER            = 1 << 1;
    public static final int CONTACT_PERMISSION      = 1 << 2;
    public static final int IS_MUTED                = 1 << 3;
    public static final int IS_BLOCKED              = 1 << 4;
    public static final int IS_ADMIN_BLOCKED        = 1 << 5;
    public static final int IS_FAVOURITE            = 1 << 6;
    public static final int IS_ARCHIVED             = 1 << 7;
    public static final int SEEN_RECEIPT            = 1 << 8;
    public static final int HIDE_PROFILE            = 1 << 9;
    public static final int IS_DELETED              = 1 << 10;
    public static final int IS_SYNCED               = 1 << 11;
    public static final int NOTIFICATION_MUTED      = 1 << 12;
    public static final int MEDIA_AUTO_DOWNLOAD     = 1 << 13;
    public static final int E2E_ENABLED             = 1 << 14;
    public static final int DO_NOT_DISTURB          = 1 << 15;
    public static final int IS_VERIFIED             = 1 << 16;
    public static final int PIN_TO_TOP              = 1 << 17;
    public static final int CUSTOM_RINGTONE         = 1 << 18;
    public static final int LIVE_LOCATION_SHARING   = 1 << 19;
    public static final int BIRTHDAY_REMINDER       = 1 << 20;
    public static final int AUTO_ACCEPT_CALLS       = 1 << 21;
    public static final int IS_ENTERPRISE_USER      = 1 << 31;

    // ── Core operations ──────────────────────────────────────────
    public static boolean has(int props, int bit)       { return (props & bit) != 0; }
    public static int     set(int props, int bit)       { return props | bit; }
    public static int     clear(int props, int bit)     { return props & ~bit; }
    public static int     toggle(int props, int bit)    { return props ^ bit; }

    public static boolean hasAll(int props, int... bits) {
        for (int bit : bits) if (!has(props, bit)) return false;
        return true;
    }

    public static boolean hasNone(int props, int... bits) {
        for (int bit : bits) if (has(props, bit)) return false;
        return true;
    }

    // ── Factory helpers ──────────────────────────────────────────

    /** Initial properties when I add a registered app user */
    public static int newForwardAppUserContact() {
        return set(set(set(0, IS_FORWARD), IS_CHAT_USER), IS_SYNCED);
        // = 0b00000111 = 7
    }

    /** Initial properties when I add a phone-only contact (not on app yet) */
    public static int newForwardPhoneContact() {
        return set(set(0, IS_FORWARD), IS_SYNCED);
        // = 0b00000011 = 3  (IS_CHAT_USER not set)
    }

    /** Initial properties for the backward row (auto-created when Alice adds Bob) */
    public static int newBackwardContact() {
        return set(0, IS_CHAT_USER);
        // = 0b00000010 = 2  (IS_FORWARD bit is 0)
    }

    /** Upgrade a phone-only contact when they join the app */
    public static int upgradeToAppUser(int props) {
        return set(props, IS_CHAT_USER);
    }
}
```

**Usage:**
```java
// Read
boolean isMuted   = ContactProperties.has(contact.getProperties(), IS_MUTED);
boolean isVisible = ContactProperties.hasNone(contact.getProperties(),
                        IS_BLOCKED, IS_ADMIN_BLOCKED, IS_DELETED);

// Write
contact.setProperties(ContactProperties.set(props, IS_MUTED));
contact.setProperties(ContactProperties.clear(props, IS_BLOCKED));

// SQL filter — muted contacts (single indexed column check, no join)
// WHERE (properties & 8) = 8
```

---

## 7. Architecture

```
                        ┌──────────────────────────────────┐
                        │          API Gateway              │
                        │  · Rate limiting (per user/IP)    │
                        │  · Max payload 2MB                │
                        │  · JWT validation                 │
                        └───────────────┬──────────────────┘
                                        │
               ┌────────────────────────┼────────────────────────┐
               ▼                        ▼                        ▼
   ┌───────────────────┐   ┌───────────────────┐   ┌───────────────────┐
   │  Contact Service  │   │  Contact Service  │   │  Contact Service  │
   │   (Java 21 pod)   │   │   (Java 21 pod)   │   │   (Java 21 pod)   │
   │  Virtual Threads  │   │  Virtual Threads  │   │  Virtual Threads  │
   └─────────┬─────────┘   └─────────┬─────────┘   └─────────┬─────────┘
             └─────────────────┬──────┘─────────────────────┘
                               │
          ┌────────────────────┼─────────────────────┐
          ▼                    ▼                     ▼
 ┌──────────────────┐  ┌──────────────┐   ┌──────────────────────┐
 │  Redis Cluster   │  │    Kafka     │   │  Tenant Config Cache │
 │                  │  │              │   │  (Redis-backed        │
 │  · Config cache  │  │  Topics:     │   │   DistributedStore)  │
 │  · Mobile hash   │  │  contact-    │   └──────────────────────┘
 │    lookup cache  │  │  events      │
 │  · Roster locks  │  │              │   Downstream consumers:
 │  · Session state │  │  ┌─────────┐ │   · Chat Service
 └──────────────────┘  │  │ Retained│ │   · Notification Service
                        │  │ 7 days  │ │   · Presence Service
                        │  └─────────┘ │   · Analytics
                        └──────────────┘
                               │
          ┌────────────────────┼──────────────────────┐
          ▼                    ▼                      ▼
 ┌─────────────────┐  ┌──────────────────┐  ┌───────────────────┐
 │   MySQL 8.0+    │  │   MySQL 8.0+     │  │   MySQL 8.0+      │
 │  Tenant A       │  │  Tenant B        │  │  Default          │
 │  Primary        │  │  Primary         │  │  (connection_     │
 │  + 2 Replicas   │  │  + 2 Replicas    │  │   config table)   │
 └─────────────────┘  └──────────────────┘  └───────────────────┘
```

---

## 8. Contact Sync — Data Flow

### 8.1 Add Contacts (`POST /syncContacts`)

```
1. Receive request
   { addContacts: [{name: "Alice", mobileNumber: "+919876543210"}] }
   Headers: username=bob, userdomain=example.com

2. Validate & normalise
   · Strip spaces/dashes from mobile numbers
   · Reject contacts with number ≤ 6 digits
   · Deduplicate within the request
   · @Size(max=50000) on contact list — enforced at controller layer

3. Resolve tenant
   · DistributedDataStore.get("example.com")
   · L1: Caffeine cache (hit → ~0ms)
   · L2: Redis cache (hit → ~1ms)
   · L3: MySQL connection_config table (miss → ~5ms, populate caches)

4. Mobile → username lookup (most expensive step, cached)
   · Hash each mobile: SHA-256(normalise(mobile)) → "a3f9c2..."
   · Redis MGET "mobile:{licenseKey}:{hash}" for all numbers in one call
   · Cache hits → resolved immediately
   · Cache misses → single MySQL query (index scan on mobile_hash):
     SELECT mobile_hash, contact_username FROM contacts
     WHERE mobile_hash IN (?, ?, ...) AND license_key = ? AND contact_username IS NOT NULL
   · Populate Redis for misses (TTL = 2 hours)

5. Write contacts (batch upsert, single round-trip)
   · For each resolved contact (on app):
     FORWARD row:  (owner=bob,   contact=alice, props = IS_FORWARD|IS_CHAT_USER|IS_SYNCED)
     BACKWARD row: (owner=alice, contact=bob,   props = IS_CHAT_USER)
   · For each unresolved contact (not on app yet):
     FORWARD row only: (owner=bob, contact=NULL, mobile_hash=..., props = IS_FORWARD|IS_SYNCED)
     → Promoted to IS_CHAT_USER when that number registers

   All inserts use MySQL upsert (ON DUPLICATE KEY hits the uq_contact_pair unique key):
   INSERT INTO contacts (owner_username, mobile_hash, license_key, contact_username, properties, ...)
   VALUES (?, ?, ?, ?, ?, ...), (?, ?, ?, ?, ?, ...), ...
   ON DUPLICATE KEY UPDATE
     properties   = VALUES(properties),
     contact_name = VALUES(contact_name),
     updated_at   = CURRENT_TIMESTAMP(3)

6. Publish to Kafka topic: contact-events
   {
     "event":      "CONTACTS_SYNCED",
     "owner":      "bob",
     "licenseKey": "abc123",
     "added":      ["alice", ...],
     "deleted":    [],
     "timestamp":  "2026-04-12T10:00:00Z"
   }

7. Return HTTP 200
   { liveContacts: [{name: "Alice", jid: "alice@xmpp.example.com", mobileNumber: "..."}] }
```

### 8.2 Delete Contact

```sql
UPDATE contacts
SET properties = properties | 1024,        -- set IS_DELETED bit
    updated_at = CURRENT_TIMESTAMP(3)
WHERE owner_username = ?
  AND mobile_hash    = ?
  AND license_key    = ?
  AND is_forward     = 1;                  -- only my forward row (generated column, indexed)

-- Backward row stays. Alice may have independently added Bob.
-- Publish: { event: "CONTACT_DELETED", ... } to Kafka
```

### 8.3 Block Contact

```sql
UPDATE contacts
SET properties = properties | 16,          -- set IS_BLOCKED bit
    updated_at = CURRENT_TIMESTAMP(3)
WHERE owner_username    = ?
  AND contact_username  = ?
  AND license_key       = ?;

-- Publish: { event: "CONTACT_BLOCKED", ... } to Kafka
-- Downstream: Notification service suppresses notifications from this user
--             Presence service hides online status
--             Chat service filters messages
```

### 8.4 New User Registers (Phone Number → Username Upgrade)

```sql
-- Triggered by user registration event from Kafka (auth-events topic)

UPDATE contacts
SET contact_username = ?,                  -- newly registered username
    contact_user_id  = ?,
    properties       = properties | 2,     -- set IS_CHAT_USER bit
    updated_at       = CURRENT_TIMESTAMP(3)
WHERE mobile_hash = ?
  AND license_key = ?
  AND (properties & 2) = 0;               -- only rows where IS_CHAT_USER is not yet set

-- All users who had this number now see them as a registered app user.
-- Publish: { event: "CONTACT_JOINED_APP", ... } to Kafka
-- Downstream: Chat service can show "Alice just joined!"
```

---

## 9. API Surface

Same REST contracts as existing service. Clients see no difference.

| Method | Path | Async? | Notes |
|--------|------|--------|-------|
| `POST` | `/syncContacts` | No (sync, fast) | New bitmask internals |
| `POST` | `/syncContactsNew` | Yes — 202 Accepted | Publishes to Kafka, returns immediately |
| `GET` | `/contactsList` | No | Single-table query, <30ms |
| `POST` | `/roster` | No | Bidirectional row insert |
| `GET` | `/vcard` | No | App-layer decrypt |
| `GET` | `/userList` | No | MySQL FULLTEXT index in v1 |
| `GET` | `/vcards` | No | Batch fetch |
| `POST` | `/mail` | No | Delta sync via `updated_at` index |
| `GET` | `/enterprise/users` | No | Email domain query |
| **NEW** `PATCH` | `/contact/properties` | No | Set/clear individual bits |

### New Endpoint: `PATCH /contact/properties`

Fine-grained property update without a full sync.

```
Request:
PATCH /contact/properties
{ "contactUsername": "alice", "set": ["IS_MUTED"], "clear": ["IS_ARCHIVED"] }

SQL generated:
UPDATE contacts
SET properties = (properties | 8) & ~128,   -- set bit 3 (IS_MUTED), clear bit 7 (IS_ARCHIVED)
    updated_at = CURRENT_TIMESTAMP(3)
WHERE owner_username = ? AND contact_username = ? AND license_key = ?

Response:
{ "properties": 11, "flags": { "isForward": true, "isChatUser": true, "isMuted": true } }
```

---

## 10. What Changes for Each Team

### Backend (Contact Service)
- Reuse: `EnvInitializer`, Docker/Helm pipeline, AES-256-CBC scheme, all DTO shapes
- Rewrite: all services and repositories against new schema
- New: `ContactProperties.java`, `DistributedDataStore`, Kafka producer

### Infrastructure
- Add Kafka cluster (GCP: Confluent Cloud or self-hosted on GKE)
- MySQL 8.0.13+ — GCP Cloud SQL for MySQL (same as existing service, no change in DB engine)
- Add MySQL read replicas per tenant (GCP Cloud SQL supports this natively)
- Redis Cluster (already exists, reuse)
- Keep all GKE / Helm / Artifact Registry setup

### Other Services (Chat, Notification, Presence)
- Subscribe to Kafka `contact-events` topic instead of polling
- Events: `CONTACTS_SYNCED`, `CONTACT_DELETED`, `CONTACT_BLOCKED`, `CONTACT_JOINED_APP`

### Mobile / Client
- No API contract changes
- New `properties` field in contact list response (additive, non-breaking)

---

## 11. Performance Targets

| Operation | Target p50 | Target p99 | Basis |
|-----------|-----------|-----------|-------|
| Contact sync — 500 contacts | < 50ms | < 150ms | 2 batch upserts, 1 Kafka publish |
| Contact list — 500 contacts | < 10ms | < 30ms | Single indexed table scan |
| Mobile → username (Redis hit) | < 2ms | < 5ms | Redis MGET |
| Mobile → username (DB miss) | < 10ms | < 25ms | Index scan on `mobile_hash` |
| Block / mute contact | < 5ms | < 15ms | Single UPDATE, bitmask OR |
| vCard lookup | < 5ms | < 15ms | PK lookup + app decrypt |

---

## 12. Open Questions

| # | Question | Recommended Default |
|---|----------|-------------------|
| 1 | Max contacts per user? | 10,000 — enforced at API layer |
| 2 | Who can write `IS_ADMIN_BLOCKED`? | Admin service only — guard in service layer |
| 3 | Backward row — store contact's name for them? | Yes, separate `contact_name` per row |
| 4 | Kafka topic partitioning strategy? | Partition by `license_key` — ensures ordering per tenant |
| 5 | Should we store contact properties audit log? | Yes — `contact_properties_audit` table for compliance |
| 6 | Multi-device property sync (phone + tablet)? | Last-write-wins on `updated_at` |
| 7 | MySQL minimum version enforcement? | Require 8.0.13+ — functional/generated columns and `KEY` partitioning are essential. Add a startup version check. |
