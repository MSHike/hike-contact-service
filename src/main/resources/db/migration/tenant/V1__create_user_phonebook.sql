-- Tenant DB: uploaded contacts snapshot (for auto-upgrade on new user registration)
CREATE TABLE IF NOT EXISTS user_phonebook (
    user_id         BIGINT          NOT NULL,
    hashed_phone    CHAR(64)        NOT NULL,
    contact_name    VARCHAR(255),
    created_at      DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at      DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
                                    ON UPDATE CURRENT_TIMESTAMP(3),

    PRIMARY KEY (user_id, hashed_phone)
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_unicode_ci
  PARTITION BY KEY (user_id)
  PARTITIONS 16;
