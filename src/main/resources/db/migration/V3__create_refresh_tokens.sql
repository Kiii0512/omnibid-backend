-- V3__create_refresh_tokens.sql
-- Stores SHA-256 hashes of opaque refresh tokens with family tracking for rotation and reuse detection.

CREATE TABLE `refresh_tokens` (
    `id` BIGINT AUTO_INCREMENT PRIMARY KEY,
    `user_id` BIGINT NOT NULL,
    `family_id` VARCHAR(36) NOT NULL,
    `token_hash` VARCHAR(64) NOT NULL UNIQUE,
    `expires_at` DATETIME(3) NOT NULL,
    `revoked_at` DATETIME(3) NULL DEFAULT NULL,
    `replaced_by_hash` VARCHAR(64) DEFAULT NULL,
    `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    INDEX `idx_refresh_tokens_user` (`user_id`),
    INDEX `idx_refresh_tokens_family` (`family_id`),
    INDEX `idx_refresh_tokens_expires` (`expires_at`),
    CONSTRAINT `fk_refresh_tokens_user` FOREIGN KEY (`user_id`) REFERENCES `users`(`id`) ON DELETE CASCADE
) ENGINE=InnoDB;
