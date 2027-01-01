-- V11__shops_reviews_and_watchlist.sql
-- (1) shops (1-1 with user) + idempotent backfill for existing sellers
-- (2) buyer reputation columns on users
-- (3) two-way reviews table
-- (4) watchlists table + opening_soon_notified_at & watch_count on auctions
-- (5) extend notifications.type ENUM with WATCHLIST_STARTING_SOON, NEW_REVIEW, SAVED_SEARCH_MATCH

CREATE TABLE `shops` (
    `id` BIGINT AUTO_INCREMENT PRIMARY KEY,
    `owner_id` BIGINT NOT NULL,
    `shop_name` VARCHAR(100) NOT NULL,
    `slug` VARCHAR(120) NOT NULL,
    `description` VARCHAR(1000) NULL DEFAULT NULL,
    `banner_url` VARCHAR(500) NULL DEFAULT NULL,
    `banner_public_id` VARCHAR(255) NULL DEFAULT NULL,
    `rating_avg` DECIMAL(3,2) NOT NULL DEFAULT 0.00,
    `rating_count` INT NOT NULL DEFAULT 0,
    `weighted_score` DECIMAL(4,3) NOT NULL DEFAULT 0.000,
    `completed_orders_count` INT NOT NULL DEFAULT 0,
    `is_active` TINYINT(1) NOT NULL DEFAULT 1,
    `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    `updated_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    UNIQUE KEY `uk_shops_owner` (`owner_id`),
    UNIQUE KEY `uk_shops_slug` (`slug`),
    INDEX `idx_shops_rank` (`is_active`, `weighted_score` DESC, `rating_count` DESC, `completed_orders_count` DESC),
    CONSTRAINT `fk_shops_owner` FOREIGN KEY (`owner_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB;

INSERT INTO `shops` (`owner_id`, `shop_name`, `slug`, `completed_orders_count`, `is_active`)
SELECT
    u.`id`,
    LEFT(u.`full_name`, 100),
    CONCAT('shop-', u.`id`),
    COALESCE((SELECT COUNT(*) FROM `orders` o WHERE o.`seller_id` = u.`id` AND o.`status` = 'COMPLETED'), 0),
    1
FROM `users` u
WHERE (EXISTS (SELECT 1 FROM `products` p WHERE p.`seller_id` = u.`id`)
    OR EXISTS (SELECT 1 FROM `auctions` a WHERE a.`seller_id` = u.`id`))
  AND NOT EXISTS (SELECT 1 FROM `shops` s WHERE s.`owner_id` = u.`id`);

ALTER TABLE `users` ADD COLUMN `buyer_rating_avg` DECIMAL(3,2) NOT NULL DEFAULT 0.00;
ALTER TABLE `users` ADD COLUMN `buyer_rating_count` INT NOT NULL DEFAULT 0;
ALTER TABLE `users` ADD COLUMN `buyer_weighted_score` DECIMAL(4,3) NOT NULL DEFAULT 0.000;

CREATE TABLE `reviews` (
    `id` BIGINT AUTO_INCREMENT PRIMARY KEY,
    `order_id` BIGINT NOT NULL,
    `reviewer_id` BIGINT NOT NULL,
    `reviewee_id` BIGINT NOT NULL,
    `review_role` VARCHAR(25) NOT NULL,
    `rating` TINYINT NOT NULL,
    `comment` VARCHAR(1000) NULL DEFAULT NULL,
    `edited_at` DATETIME(3) NULL DEFAULT NULL,
    `is_hidden` TINYINT(1) NOT NULL DEFAULT 0,
    `hidden_reason` VARCHAR(500) NULL DEFAULT NULL,
    `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    `updated_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    UNIQUE KEY `uk_reviews_order_reviewer` (`order_id`, `reviewer_id`),
    INDEX `idx_reviews_reviewee_role` (`reviewee_id`, `review_role`, `is_hidden`, `created_at` DESC),
    INDEX `idx_reviews_order` (`order_id`),
    CONSTRAINT `chk_reviews_rating` CHECK (`rating` BETWEEN 1 AND 5),
    CONSTRAINT `chk_reviews_parties` CHECK (`reviewer_id` <> `reviewee_id`),
    CONSTRAINT `fk_reviews_order` FOREIGN KEY (`order_id`) REFERENCES `orders` (`id`),
    CONSTRAINT `fk_reviews_reviewer` FOREIGN KEY (`reviewer_id`) REFERENCES `users` (`id`),
    CONSTRAINT `fk_reviews_reviewee` FOREIGN KEY (`reviewee_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB;

CREATE TABLE `watchlists` (
    `id` BIGINT AUTO_INCREMENT PRIMARY KEY,
    `user_id` BIGINT NOT NULL,
    `auction_id` BIGINT NOT NULL,
    `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY `uk_watchlists_user_auction` (`user_id`, `auction_id`),
    INDEX `idx_watchlists_user_created` (`user_id`, `created_at` DESC),
    INDEX `idx_watchlists_auction` (`auction_id`),
    CONSTRAINT `fk_watchlists_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`),
    CONSTRAINT `fk_watchlists_auction` FOREIGN KEY (`auction_id`) REFERENCES `auctions` (`id`)
) ENGINE=InnoDB;

ALTER TABLE `auctions` ADD COLUMN `opening_soon_notified_at` DATETIME(3) NULL DEFAULT NULL;
ALTER TABLE `auctions` ADD COLUMN `watch_count` INT NOT NULL DEFAULT 0;
CREATE INDEX `idx_auctions_opening_soon` ON `auctions` (`status`, `opening_soon_notified_at`, `start_time`);

ALTER TABLE `notifications`
    MODIFY COLUMN `type` ENUM(
        'OUTBID',
        'AUCTION_RESULT',
        'AUCTION_CANCELLED',
        'ORDER_UPDATE',
        'REPORT_RESOLVED',
        'AUCTION_ENDING_SOON',
        'ACCOUNT_WARNING',
        'ACCOUNT_BANNED',
        'WATCHLIST_STARTING_SOON',
        'NEW_REVIEW',
        'SAVED_SEARCH_MATCH'
    ) NOT NULL;
