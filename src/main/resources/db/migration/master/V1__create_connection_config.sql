-- Master DB: tenant routing table
CREATE TABLE IF NOT EXISTS connection_config (
    api_domain       VARCHAR(255)  NOT NULL,
    db_host          VARCHAR(255)  NOT NULL,
    db_port          INT           NOT NULL DEFAULT 3306,
    db_name          VARCHAR(255)  NOT NULL,
    db_username      VARCHAR(255)  NOT NULL,
    db_password_enc  VARCHAR(512)  NOT NULL   COMMENT 'AES-256 encrypted, decrypted in-app',
    is_active        TINYINT(1)    NOT NULL DEFAULT 1,
    created_at       DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at       DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
                                   ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (api_domain)
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_unicode_ci;
