-- V15__support_chat.sql
-- (1) support_conversations table (1 fixed support thread per user with Admin)
-- (2) support_chat_messages table
-- (3) extend notifications.type ENUM with SUPPORT_CHAT_MESSAGE (total 13 values)

CREATE TABLE `support_conversations` (
    `id` BIGINT AUTO_INCREMENT PRIMARY KEY,
    `user_id` BIGINT NOT NULL,
    `last_message_id` BIGINT NULL DEFAULT NULL,
    `last_message_at` DATETIME(3) NULL DEFAULT NULL,
    `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    `updated_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    UNIQUE KEY `uk_support_conv_user` (`user_id`),
    INDEX `idx_support_conv_activity` (`last_message_at` DESC, `id` DESC),
    CONSTRAINT `fk_support_conv_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB;

CREATE TABLE `support_chat_messages` (
    `id` BIGINT AUTO_INCREMENT PRIMARY KEY,
    `conversation_id` BIGINT NOT NULL,
    `sender_id` BIGINT NOT NULL,
    `sender_role` ENUM('USER', 'ADMIN') NOT NULL,
    `content` VARCHAR(1000) NOT NULL,
    `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    `read_at` DATETIME(3) NULL DEFAULT NULL,
    INDEX `idx_support_msg_conv_created` (`conversation_id`, `created_at` ASC, `id` ASC),
    INDEX `idx_support_msg_conv_unread` (`conversation_id`, `sender_role`, `read_at`),
    CONSTRAINT `fk_support_msg_conv` FOREIGN KEY (`conversation_id`) REFERENCES `support_conversations` (`id`),
    CONSTRAINT `fk_support_msg_sender` FOREIGN KEY (`sender_id`) REFERENCES `users` (`id`)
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
        'ORDER_CHAT_MESSAGE',
        'SUPPORT_CHAT_MESSAGE'
    ) NOT NULL;
