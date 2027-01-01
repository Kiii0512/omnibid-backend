-- V12__relist_saved_searches_and_email_prefs.sql
-- (1) relisted_from_auction_id & saved_search_notified_at on auctions (+ backfill old auctions)
-- (2) saved_searches table
-- (3) user_email_preferences table

ALTER TABLE `auctions` ADD COLUMN `relisted_from_auction_id` BIGINT NULL DEFAULT NULL;
ALTER TABLE `auctions` ADD CONSTRAINT `fk_auctions_relisted_from` FOREIGN KEY (`relisted_from_auction_id`) REFERENCES `auctions` (`id`);
CREATE INDEX `idx_auctions_relisted_from` ON `auctions` (`relisted_from_auction_id`);

ALTER TABLE `auctions` ADD COLUMN `saved_search_notified_at` DATETIME(3) NULL DEFAULT NULL;
CREATE INDEX `idx_auctions_saved_search_scan` ON `auctions` (`status`, `saved_search_notified_at`, `start_time`);

UPDATE `auctions`
SET `saved_search_notified_at` = CURRENT_TIMESTAMP(3)
WHERE `saved_search_notified_at` IS NULL
  AND `status` IN ('ACTIVE', 'ENDED', 'UNSOLD', 'CANCELLED');

CREATE TABLE `saved_searches` (
    `id` BIGINT AUTO_INCREMENT PRIMARY KEY,
    `user_id` BIGINT NOT NULL,
    `label` VARCHAR(100) NOT NULL,
    `query_text` VARCHAR(150) NULL DEFAULT NULL,
    `category_id` BIGINT NULL DEFAULT NULL,
    `min_price` DECIMAL(15,0) NULL DEFAULT NULL,
    `max_price` DECIMAL(15,0) NULL DEFAULT NULL,
    `sort_by` VARCHAR(40) NULL DEFAULT NULL,
    `use_count` INT NOT NULL DEFAULT 0,
    `last_used_at` DATETIME(3) NULL DEFAULT NULL,
    `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    `updated_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    INDEX `idx_saved_searches_user_used` (`user_id`, `last_used_at` DESC, `created_at` DESC),
    INDEX `idx_saved_searches_category` (`category_id`),
    CONSTRAINT `fk_saved_searches_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`),
    CONSTRAINT `fk_saved_searches_category` FOREIGN KEY (`category_id`) REFERENCES `categories` (`id`)
) ENGINE=InnoDB;

CREATE TABLE `user_email_preferences` (
    `user_id` BIGINT NOT NULL PRIMARY KEY,
    `leader_ending_soon_email` TINYINT(1) NOT NULL DEFAULT 1,
    `watchlist_opening_soon_email` TINYINT(1) NOT NULL DEFAULT 1,
    `new_review_email` TINYINT(1) NOT NULL DEFAULT 1,
    `saved_search_email` TINYINT(1) NOT NULL DEFAULT 0,
    `updated_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    CONSTRAINT `fk_user_email_preferences_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB;
