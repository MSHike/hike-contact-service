# Hike Contact Service

Multi-tenant contact sync and discovery microservice for a messaging platform. Handles contact resolution, forward/backward contact pair management, and real-time contact upgrades when new users register.

## Tech Stack

- **Java 21** with virtual threads enabled
- **Spring Boot 3.3.4** (Web, Data JPA, Data Redis, Kafka, Actuator, Validation)
- **MySQL 8.0.13+** (database-per-tenant architecture)
- **Redis 7** (phone hash cache, tenant config cache)
- **Apache Kafka** (event-driven contact upgrades and downstream notifications)
- **Flyway** (database migrations)
- **Lombok** (boilerplate reduction)
- **SpringDoc OpenAPI** (API documentation)

## Prerequisites

- JDK 21+
- Maven 3.9+
- MySQL 8.0.13+
- Redis 7+
- Apache Kafka 3.x
- Docker (optional, for containerized deployment)

## Getting Started

### Build

```bash
mvn clean package -DskipTests
```

### Run Locally

```bash
# Set required environment variables (see Configuration section)
export MASTER_DB_HOST=localhost
export MASTER_DB_PORT=3306
export MASTER_DB_NAME=contact_master
export MASTER_DB_USER=root
export MASTER_DB_PASSWORD=secret
export REDIS_HOST=localhost
export REDIS_PORT=6379
export KAFKA_BOOTSTRAP_SERVERS=localhost:9092

mvn spring-boot:run
```

### Docker

```bash
docker build -t hike-contact-service .
docker run -p 8080:8080 \
  -e MASTER_DB_HOST=host.docker.internal \
  -e REDIS_HOST=host.docker.internal \
  -e KAFKA_BOOTSTRAP_SERVERS=host.docker.internal:9092 \
  hike-contact-service
```

## Architecture

### Multi-Tenant Design

Each tenant (identified by `X-Api-Domain` header) has its own MySQL database. A master database holds a `connection_config` table that maps tenant domains to their database connection details.

- **Master DB**: Tenant registry (`connection_config` table)
- **Tenant DB**: `user_phonebook` and `contacts` tables per tenant

### Contact Model

Each matched contact produces two entries:
- **Forward entry**: User A added User B (properties = `FORWARD_MATCHED` = 7)
- **Backward entry**: User B is known by User A (properties = `BACKWARD_MATCHED` = 2)

### Bitmask Properties

The `contacts.properties` column uses bitwise flags:

| Bit | Constant           | Value | Description               |
|-----|--------------------|-------|---------------------------|
| 0   | IS_FORWARD         | 1     | Forward contact entry     |
| 1   | IS_CHAT_USER       | 2     | Registered app user       |
| 2   | IS_SYNCED          | 4     | Synced from phonebook     |
| 3   | IS_MUTED           | 8     | Muted conversation        |
| 4   | IS_BLOCKED         | 16    | Blocked by user           |
| 5   | IS_ADMIN_BLOCKED   | 32    | Blocked by admin          |
| 6   | IS_FAVOURITE       | 64    | Favourited contact        |
| 7   | IS_ARCHIVED        | 128   | Archived conversation     |
| 10  | IS_DELETED         | 1024  | Soft-deleted              |

### Event Flow

1. **Contact Sync**: Client sends hashed phone list -> resolve via Redis -> upsert forward+backward pairs -> publish `contact-events`
2. **User Registration**: Kafka `user-registered` event -> find pending phonebook entries -> auto-upgrade to matched contacts -> publish `contact-events`

## API Endpoints

| Method | Path                       | Description                                  |
|--------|----------------------------|----------------------------------------------|
| POST   | `/v1/contacts/sync`        | Sync contacts (resolve + upsert pairs)       |
| GET    | `/v1/contacts/updates`     | Get contact changes since sync token         |
| POST   | `/v1/contacts/resolve`     | Resolve hashed phones to user IDs            |
| GET    | `/v1/contacts/discover`    | Get contact suggestions (who added you)      |
| POST   | `/v1/contacts/upload`      | Upload contacts (async for large lists)      |
| DELETE | `/v1/contacts/sync`        | Soft-delete all forward contacts             |
| POST   | `/admin/cache/invalidate/{domain}` | Invalidate tenant config cache     |

### Headers

| Header         | Required | Description                          |
|----------------|----------|--------------------------------------|
| X-Api-Domain   | Yes      | Tenant identifier (all endpoints)    |
| X-User-Id      | Yes*     | Authenticated user ID (*most endpoints) |

## Configuration

### Environment Variables

| Variable                | Default              | Description                          |
|-------------------------|----------------------|--------------------------------------|
| MASTER_DB_HOST          | localhost            | Master database host                 |
| MASTER_DB_PORT          | 3306                 | Master database port                 |
| MASTER_DB_NAME          | contact_master       | Master database name                 |
| MASTER_DB_USERNAME      | root                 | Master database username             |
| MASTER_DB_PASSWORD      | -                    | Master database password             |
| REDIS_HOST              | localhost            | Redis host                           |
| REDIS_PORT              | 6379                 | Redis port                           |
| KAFKA_BOOTSTRAP_SERVERS | localhost:9092       | Kafka broker addresses               |
| SERVER_PORT             | 8080                 | Application port                     |

### Application Properties

```yaml
contact-service:
  sync:
    max-contacts-per-request: 5000
    batch-size: 500
    async-threshold: 5000
  cache:
    phone-hash-ttl-hours: 2
    tenant-config-ttl-minutes: 5
  kafka:
    topic:
      user-registered: user-registered
      contact-events: contact-events
```

### Profiles

- **default**: Local development
- **staging**: Staging environment
- **prod**: Production with optimized pool sizes and logging

## Database Migrations

Flyway manages schema migrations. Migration scripts are located at:
- Master DB: `src/main/resources/db/migration/master/`
- Tenant DB: Applied per-tenant on first connection

## Testing

```bash
# Run all tests
mvn test

# Run specific test class
mvn test -Dtest=ContactPropertiesTest

# Run with coverage
mvn test jacoco:report
```

Tests use H2 in MySQL compatibility mode for the database layer and Mockito for service-level unit tests.

## API Documentation

When running locally, Swagger UI is available at:
```
http://localhost:8080/swagger-ui.html
```
