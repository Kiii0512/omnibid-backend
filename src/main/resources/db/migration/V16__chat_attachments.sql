-- V16__chat_attachments.sql
-- Shared image attachments table for Order Chat (V13) and Support Chat (V15)

CREATE TABLE `chat_attachments` (
    `id` BIGINT AUTO_INCREMENT PRIMARY KEY,
    `scope` ENUM('ORDER', 'SUPPORT') NOT NULL,
    `target_id` BIGINT NOT NULL,
    `order_chat_message_id` BIGINT NULL DEFAULT NULL,
    `support_chat_message_id` BIGINT NULL DEFAULT NULL,
    `uploader_id` BIGINT NOT NULL,
    `public_id` VARCHAR(255) NOT NULL,
    `url` VARCHAR(700) NOT NULL,
    `original_filename` VARCHAR(255) NOT NULL,
    `content_type` VARCHAR(80) NOT NULL,
    `file_size_bytes` BIGINT NOT NULL,
    `width` INT NULL DEFAULT NULL,
    `height` INT NULL DEFAULT NULL,
    `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    INDEX `idx_chat_att_order_msg` (`order_chat_message_id`),
    INDEX `idx_chat_att_support_msg` (`support_chat_message_id`),
    INDEX `idx_chat_att_scope_target` (`scope`, `target_id`),
    CONSTRAINT `fk_chat_att_order_msg` FOREIGN KEY (`order_chat_message_id`) REFERENCES `order_chat_messages` (`id`),
    CONSTRAINT `fk_chat_att_support_msg` FOREIGN KEY (`support_chat_message_id`) REFERENCES `support_chat_messages` (`id`),
    CONSTRAINT `fk_chat_att_uploader` FOREIGN KEY (`uploader_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB;
