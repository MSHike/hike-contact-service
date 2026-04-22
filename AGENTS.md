# Agent Instructions for hike-contact-service

## Project overview
Multi-tenant contact sync & discovery microservice for a messaging app.

## Tech stack
- Java 21, Spring Boot 3.3.4, MySQL 8.0.13+, Redis 7, Apache Kafka
- Virtual threads enabled (spring.threads.virtual.enabled=true)
- Lombok for boilerplate reduction
- Flyway for DB migrations

## Architecture
- Multi-tenant: database-per-tenant routing via X-Api-Domain header
- Master DB: connection_config table (tenant registry)
- Tenant DB: user_phonebook + contacts tables
- Forward + backward contact entries, partitioned by user_id
- Bitmask properties column (see ContactProperties.java for bit definitions)

## Key packages
- `config/` -- Spring configuration (datasources, Redis, Kafka, web)
- `tenant/` -- Multi-tenant infrastructure (context, routing, entities, repos)
- `master/` -- Master DB entities and repositories
- `service/` -- Business logic (sync, discover, upgrade, cache)
- `controller/` -- REST endpoints
- `kafka/` -- Event consumers and producers
- `constants/` -- ContactProperties bitmask constants
- `exception/` -- Global exception handler and custom exceptions
- `health/` -- Custom health indicators (Redis + master DB)

## Key patterns
- TenantContext (ThreadLocal) holds current tenant for request duration
- TenantInterceptor extracts X-Api-Domain and sets context
- TenantRoutingDataSource routes to correct tenant DB
- Redis keys namespaced: {apiDomain}:phone:{hash}, cfg:{apiDomain}
- Sync token = base64(epoch_millis) from contacts.updated_at

## Important files
- `ContactProperties.java` -- All bitmask constants. Any new contact flag goes here.
- `ContactSyncService.java` -- Core sync logic. Most business rules live here.
- `TenantDataSourceManager.java` -- Creates/caches per-tenant DB connection pools.
- `ContactRepository.java` -- Native upsert queries with ON DUPLICATE KEY UPDATE.
- `GlobalExceptionHandler.java` -- Centralized error handling. All API errors return ApiError record.
- `UserRegisteredConsumer.java` -- Kafka consumer for auto-upgrading contacts on new user registration.
- `ServiceHealthIndicator.java` -- Custom health check for Redis and master DB.

## Testing
- Unit tests in src/test with Mockito
- H2 in MySQL mode for test database
- @WebMvcTest for controller-level integration tests
- Run: mvn test

## Common tasks
- Adding a new contact property: add bit to ContactProperties.java, no DB migration needed
- Adding a new tenant: insert into connection_config in master DB
- Debugging tenant routing: check Redis key cfg:{domain}, check TenantDataSourceManager logs
- Adding a new API error case: add handler method to GlobalExceptionHandler.java
- Adding a new Kafka consumer: create consumer class in kafka/consumer/, add topic to AppProperties

## Error handling
All exceptions are caught by GlobalExceptionHandler and return a consistent ApiError response:
- TenantNotFoundException -> 404
- TenantInactiveException -> 403
- MethodArgumentNotValidException -> 400 (validation field errors)
- ConstraintViolationException -> 400
- MissingRequestHeaderException -> 400
- IllegalArgumentException -> 400
- Unhandled exceptions -> 500 (generic message, full stack trace logged)

## Kafka topics
- `user-registered` (consumed): triggers contact auto-upgrade when a new user registers
- `contact-events` (produced): emits CONTACT_ADDED, CONTACT_REMOVED, CONTACT_UPGRADED events
