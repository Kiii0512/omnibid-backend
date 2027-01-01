-- V13__order_chat_messages.sql
-- (1) order_chat_messages table for 1-1 order-scoped chat
-- (2) extend notifications.type ENUM with ORDER_CHAT_MESSAGE (total 12 values)

CREATE TABLE `order_chat_messages` (
    `id` BIGINT AUTO_INCREMENT PRIMARY KEY,
    `order_id` BIGINT NOT NULL,
    `sender_id` BIGINT NOT NULL,
    `content` VARCHAR(1000) NOT NULL,
    `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    `read_at` DATETIME(3) NULL DEFAULT NULL,
    INDEX `idx_order_chat_order_created` (`order_id`, `created_at` ASC, `id` ASC),
    INDEX `idx_order_chat_order_unread` (`order_id`, `sender_id`, `read_at`),
    CONSTRAINT `fk_order_chat_order` FOREIGN KEY (`order_id`) REFERENCES `orders` (`id`),
    CONSTRAINT `fk_order_chat_sender` FOREIGN KEY (`sender_id`) REFERENCES `users` (`id`)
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
        'ACCOUNT_BANNED',
        'WATCHLIST_STARTING_SOON',
        'NEW_REVIEW',
        'SAVED_SEARCH_MATCH',
        'ORDER_CHAT_MESSAGE'
    ) NOT NULL;
