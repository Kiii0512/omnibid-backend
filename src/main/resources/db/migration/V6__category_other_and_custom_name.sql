-- V6__category_other_and_custom_name.sql
-- Protect system category "Khác" (slug = 'khac') and add nullable custom_category_name on products.

ALTER TABLE `categories` ADD COLUMN `is_system` TINYINT(1) NOT NULL DEFAULT 0;

INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`)
SELECT 'Khác', 'khac', 'shapes', 1
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `categories` WHERE `slug` = 'khac');

UPDATE `categories` SET `is_system` = 1 WHERE `slug` = 'khac';

ALTER TABLE `products` ADD COLUMN `custom_category_name` VARCHAR(100) NULL DEFAULT NULL;
