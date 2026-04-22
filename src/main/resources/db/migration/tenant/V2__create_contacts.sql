CREATE TABLE IF NOT EXISTS contacts (
    id                  BIGINT          NOT NULL AUTO_INCREMENT,
    user_id             BIGINT          NOT NULL,
    contact_user_id     BIGINT          NOT NULL,
    contact_name        VARCHAR(255),
    properties          INT UNSIGNED    NOT NULL DEFAULT 0,
    is_forward          TINYINT UNSIGNED GENERATED ALWAYS AS (properties & 1) STORED,
    created_at          DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at          DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
                                        ON UPDATE CURRENT_TIMESTAMP(3),
    -- PK must include `user_id` because the table is partitioned by it.
    -- MySQL rule: every unique/primary key of a partitioned table must contain
    -- all columns in the partitioning function. `id` stays first so it remains
    -- a valid AUTO_INCREMENT target.
    PRIMARY KEY (id, user_id),
    UNIQUE KEY  uq_contact (user_id, contact_user_id, is_forward),
    INDEX       idx_user   (user_id),
    INDEX       idx_contact_user (contact_user_id, user_id)
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_unicode_ci
  PARTITION BY KEY (user_id)
  PARTITIONS 16;
