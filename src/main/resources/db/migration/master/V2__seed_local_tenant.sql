-- Local development seed: registers 'local.hike.com' tenant
-- pointing at the same MySQL instance on port 3306.
-- Safe to run in all environments; ON DUPLICATE KEY makes it idempotent.
-- For staging/prod, add real tenants via a separate migration or admin API.

INSERT INTO connection_config
    (api_domain, db_host, db_port, db_name, db_username, db_password_enc, is_active)
VALUES
    ('local.hike.com', 'localhost', 3306, 'hike_tenant_local', 'root', '', 1)
ON DUPLICATE KEY UPDATE
    db_host         = VALUES(db_host),
    db_port         = VALUES(db_port),
    db_name         = VALUES(db_name),
    db_username     = VALUES(db_username),
    db_password_enc = VALUES(db_password_enc),
    is_active       = VALUES(is_active);
