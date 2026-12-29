-- V10__antisniping_and_autobid.sql
-- (1) Anti-sniping columns on auctions: extension_count, original_end_time
-- (2) Auto-bid flag on bids: is_auto
-- (3) auto_bids table for proxy bidding with secret max_amount

ALTER TABLE `auctions` ADD COLUMN `extension_count` INT NOT NULL DEFAULT 0;
ALTER TABLE `auctions` ADD COLUMN `original_end_time` DATETIME(3) NULL DEFAULT NULL;

ALTER TABLE `bids` ADD COLUMN `is_auto` TINYINT(1) NOT NULL DEFAULT 0;

CREATE TABLE `auto_bids` (
    `id` BIGINT AUTO_INCREMENT PRIMARY KEY,
    `auction_id` BIGINT NOT NULL,
    `user_id` BIGINT NOT NULL,
    `max_amount` DECIMAL(15,0) NOT NULL,
    `status` VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    `updated_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    UNIQUE KEY `uk_auto_bids_auction_user` (`auction_id`, `user_id`),
    INDEX `idx_auto_bids_auction_rank` (`auction_id`, `status`, `max_amount` DESC, `created_at` ASC, `id` ASC),
    CONSTRAINT `chk_auto_bids_max_amount` CHECK (`max_amount` > 0),
    CONSTRAINT `fk_auto_bids_auction` FOREIGN KEY (`auction_id`) REFERENCES `auctions` (`id`),
    CONSTRAINT `fk_auto_bids_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB;
