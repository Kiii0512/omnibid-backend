-- V8__recommendations_alerts_and_strikes.sql
-- (1) user_auction_views for personalized homepage recommendations and view tracking
-- (2) ending_soon_notified_at on auctions & winner_email_sent_at on orders
-- (3) warning_count / banned_at / ban_reason on users & user_strikes table
-- (4) extend notifications.type ENUM with AUCTION_ENDING_SOON, ACCOUNT_WARNING, ACCOUNT_BANNED

CREATE TABLE `user_auction_views` (
    `id` BIGINT AUTO_INCREMENT PRIMARY KEY,
    `user_id` BIGINT NOT NULL,
    `auction_id` BIGINT NOT NULL,
    `category_id` BIGINT NOT NULL,
    `view_count` INT NOT NULL DEFAULT 1,
    `last_viewed_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY `uk_user_auction_views_user_auction` (`user_id`, `auction_id`),
    INDEX `idx_uav_user_last_viewed` (`user_id`, `last_viewed_at` DESC),
    INDEX `idx_uav_auction_last_viewed` (`auction_id`, `last_viewed_at` DESC),
    CONSTRAINT `fk_uav_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`) ON DELETE CASCADE,
    CONSTRAINT `fk_uav_auction` FOREIGN KEY (`auction_id`) REFERENCES `auctions` (`id`) ON DELETE CASCADE,
    CONSTRAINT `fk_uav_category` FOREIGN KEY (`category_id`) REFERENCES `categories` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB;

ALTER TABLE `auctions` ADD COLUMN `ending_soon_notified_at` DATETIME(3) NULL DEFAULT NULL;
CREATE INDEX `idx_auctions_ending_soon` ON `auctions` (`status`, `ending_soon_notified_at`, `end_time`);

ALTER TABLE `orders` ADD COLUMN `winner_email_sent_at` DATETIME(3) NULL DEFAULT NULL;

ALTER TABLE `users` ADD COLUMN `warning_count` INT NOT NULL DEFAULT 0;
ALTER TABLE `users` ADD COLUMN `banned_at` DATETIME(3) NULL DEFAULT NULL;
ALTER TABLE `users` ADD COLUMN `ban_reason` VARCHAR(500) NULL DEFAULT NULL;

CREATE TABLE `user_strikes` (
    `id` BIGINT AUTO_INCREMENT PRIMARY KEY,
    `user_id` BIGINT NOT NULL,
    `order_id` BIGINT NULL DEFAULT NULL,
    `auction_id` BIGINT NULL DEFAULT NULL,
    `reason_code` VARCHAR(50) NOT NULL,
    `reason_detail` VARCHAR(500) NULL DEFAULT NULL,
    `created_by` BIGINT NULL DEFAULT NULL,
    `revoked_at` DATETIME(3) NULL DEFAULT NULL,
    `revoked_by` BIGINT NULL DEFAULT NULL,
    `revoke_reason` VARCHAR(500) NULL DEFAULT NULL,
    `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY `uk_user_strikes_order_reason` (`order_id`, `reason_code`),
    INDEX `idx_user_strikes_user_active` (`user_id`, `revoked_at`, `created_at` DESC),
    CONSTRAINT `fk_user_strikes_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`),
    CONSTRAINT `fk_user_strikes_order` FOREIGN KEY (`order_id`) REFERENCES `orders` (`id`),
    CONSTRAINT `fk_user_strikes_auction` FOREIGN KEY (`auction_id`) REFERENCES `auctions` (`id`),
    CONSTRAINT `fk_user_strikes_created_by` FOREIGN KEY (`created_by`) REFERENCES `users` (`id`),
    CONSTRAINT `fk_user_strikes_revoked_by` FOREIGN KEY (`revoked_by`) REFERENCES `users` (`id`)
) ENGINE=InnoDB;

ALTER TABLE `notifications`
    MODIFY COLUMN `type` ENUM(
        'OUTBID',
        'AUCTION_RESULT',
        'AUCTION_CANCELLED',
        'ORDER_UPDATE',
        'REPORT_RESOLVED',
        'AUCTION_ENDING_SOON',
        'ACCOUNT_WARNING',
        'ACCOUNT_BANNED'
    ) NOT NULL;
