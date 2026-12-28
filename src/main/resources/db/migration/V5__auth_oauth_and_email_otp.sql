-- V5__auth_oauth_and_email_otp.sql
-- Support Google Sign-In (nullable password_hash, user_oauth_accounts),
-- email verification (users.email_verified_at), and 6-digit OTP action tokens.

ALTER TABLE `users` MODIFY COLUMN `password_hash` VARCHAR(255) NULL;

ALTER TABLE `users` ADD COLUMN `email_verified_at` DATETIME(3) NULL DEFAULT NULL;

UPDATE `users` SET `email_verified_at` = UTC_TIMESTAMP(3) WHERE `email_verified_at` IS NULL;

CREATE TABLE `user_oauth_accounts` (
    `id` BIGINT AUTO_INCREMENT PRIMARY KEY,
    `user_id` BIGINT NOT NULL,
    `provider` VARCHAR(30) NOT NULL,
    `provider_user_id` VARCHAR(191) NOT NULL,
    `email` VARCHAR(255) NOT NULL,
    `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY `uq_oauth_provider_user` (`provider`, `provider_user_id`),
    UNIQUE KEY `uq_oauth_user_provider` (`user_id`, `provider`),
    CONSTRAINT `fk_oauth_user` FOREIGN KEY (`user_id`) REFERENCES `users`(`id`) ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE TABLE `auth_action_tokens` (
    `id` BIGINT AUTO_INCREMENT PRIMARY KEY,
    `user_id` BIGINT NOT NULL,
    `token_type` VARCHAR(30) NOT NULL,
    `token_hash` CHAR(64) NOT NULL,
    `attempt_count` INT NOT NULL DEFAULT 0,
    `expires_at` DATETIME(3) NOT NULL,
    `used_at` DATETIME(3) NULL DEFAULT NULL,
    `revoked_at` DATETIME(3) NULL DEFAULT NULL,
    `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY `uq_action_token_hash` (`token_hash`),
    INDEX `idx_action_token_user_type` (`user_id`, `token_type`, `created_at`),
    CONSTRAINT `fk_action_token_user` FOREIGN KEY (`user_id`) REFERENCES `users`(`id`) ON DELETE CASCADE
) ENGINE=InnoDB;
