-- Runs exactly once, during first boot of the mysql-master container.
-- Two responsibilities only:
--   1. Create the tenant database (same MySQL instance, different schema).
--   2. Make root reachable from the host app with an empty password.
--
-- NOTE: We do NOT INSERT into connection_config here — that table is created
-- by Flyway V1 *after* the Java app starts, so an INSERT at this stage fails
-- with "Table 'hike_master.connection_config' doesn't exist". Seeding of the
-- row is handled idempotently by Flyway migration V2__seed_local_tenant.sql.

CREATE DATABASE IF NOT EXISTS hike_tenant_local
    DEFAULT CHARACTER SET utf8mb4
    DEFAULT COLLATE utf8mb4_unicode_ci;

-- Allow app (running on host) to connect with empty password, matching
-- application.yml default MASTER_DB_PASSWORD:''.
ALTER USER 'root'@'%' IDENTIFIED WITH mysql_native_password BY '';
GRANT ALL PRIVILEGES ON hike_master.*        TO 'root'@'%';
GRANT ALL PRIVILEGES ON hike_tenant_local.*  TO 'root'@'%';
FLUSH PRIVILEGES;
