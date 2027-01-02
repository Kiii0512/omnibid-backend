-- V14__admin_audit_reports_and_shop_moderation.sql
-- (1) admin_audit_logs table
-- (2) deactivated_reason & deactivated_at on shops
-- (3) reported_shop_id & reported_review_id on reports + updated chk_reports_target

CREATE TABLE `admin_audit_logs` (
    `id` BIGINT AUTO_INCREMENT PRIMARY KEY,
    `admin_id` BIGINT NOT NULL,
    `action` VARCHAR(60) NOT NULL,
    `target_type` VARCHAR(30) NOT NULL,
    `target_id` BIGINT NULL DEFAULT NULL,
    `detail` VARCHAR(1000) NULL DEFAULT NULL,
    `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    INDEX `idx_admin_audit_created` (`created_at` DESC),
    INDEX `idx_admin_audit_target` (`target_type`, `target_id`, `created_at` DESC),
    INDEX `idx_admin_audit_admin` (`admin_id`, `created_at` DESC),
    CONSTRAINT `fk_admin_audit_admin` FOREIGN KEY (`admin_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB;

ALTER TABLE `shops` ADD COLUMN `deactivated_reason` VARCHAR(500) NULL DEFAULT NULL;
ALTER TABLE `shops` ADD COLUMN `deactivated_at` DATETIME(3) NULL DEFAULT NULL;

ALTER TABLE `reports` ADD COLUMN `reported_shop_id` BIGINT NULL DEFAULT NULL;
ALTER TABLE `reports` ADD CONSTRAINT `fk_reports_shop` FOREIGN KEY (`reported_shop_id`) REFERENCES `shops` (`id`);
CREATE INDEX `idx_reports_shop` ON `reports` (`reported_shop_id`);

ALTER TABLE `reports` ADD COLUMN `reported_review_id` BIGINT NULL DEFAULT NULL;
ALTER TABLE `reports` ADD CONSTRAINT `fk_reports_review` FOREIGN KEY (`reported_review_id`) REFERENCES `reviews` (`id`);
CREATE INDEX `idx_reports_review` ON `reports` (`reported_review_id`);

ALTER TABLE `reports` DROP CHECK `chk_reports_target`;
ALTER TABLE `reports` ADD CONSTRAINT `chk_reports_target` CHECK (
    `reported_user_id` IS NOT NULL
    OR `reported_product_id` IS NOT NULL
    OR `reported_order_id` IS NOT NULL
    OR `reported_shop_id` IS NOT NULL
    OR `reported_review_id` IS NOT NULL
);
