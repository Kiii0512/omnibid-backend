-- V7__category_hierarchy.sql
-- 2-level category hierarchy (parent_id, display_order), streamlined seed (10 parents + 41 children = 51 categories),
-- reusing existing V2 slugs (dien-thoai, may-anh, dong-ho, do-suu-tam, sach; thoi-trang kept as parent)
-- and migrating products directly attached to thoi-trang into appropriate leaf child categories.

ALTER TABLE `categories` ADD COLUMN `parent_id` BIGINT NULL DEFAULT NULL;
ALTER TABLE `categories` ADD COLUMN `display_order` INT NOT NULL DEFAULT 0;
ALTER TABLE `categories` ADD CONSTRAINT `fk_categories_parent`
    FOREIGN KEY (`parent_id`) REFERENCES `categories` (`id`) ON DELETE RESTRICT;
CREATE INDEX `idx_categories_parent_order` ON `categories` (`parent_id`, `display_order`);

-- ============================================================================
-- 1. SEED & SYNC 9 REGULAR PARENT CATEGORIES + SYSTEM CATEGORY "KHÁC"
-- ============================================================================

INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`, `parent_id`, `display_order`)
SELECT 'Công nghệ', 'cong-nghe', 'smartphone', 0, NULL, 1
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `categories` WHERE `slug` = 'cong-nghe' COLLATE utf8mb4_unicode_ci);
UPDATE `categories`
SET `name` = 'Công nghệ', `icon` = 'smartphone', `is_system` = 0, `parent_id` = NULL, `display_order` = 1
WHERE `slug` = 'cong-nghe' COLLATE utf8mb4_unicode_ci;

INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`, `parent_id`, `display_order`)
SELECT 'Đồng hồ & Trang sức', 'dong-ho-trang-suc', 'watch', 0, NULL, 2
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `categories` WHERE `slug` = 'dong-ho-trang-suc' COLLATE utf8mb4_unicode_ci);
UPDATE `categories`
SET `name` = 'Đồng hồ & Trang sức', `icon` = 'watch', `is_system` = 0, `parent_id` = NULL, `display_order` = 2
WHERE `slug` = 'dong-ho-trang-suc' COLLATE utf8mb4_unicode_ci;

INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`, `parent_id`, `display_order`)
SELECT 'Đồ cổ & Sưu tầm', 'do-co-suu-tam', 'landmark', 0, NULL, 3
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `categories` WHERE `slug` = 'do-co-suu-tam' COLLATE utf8mb4_unicode_ci);
UPDATE `categories`
SET `name` = 'Đồ cổ & Sưu tầm', `icon` = 'landmark', `is_system` = 0, `parent_id` = NULL, `display_order` = 3
WHERE `slug` = 'do-co-suu-tam' COLLATE utf8mb4_unicode_ci;

INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`, `parent_id`, `display_order`)
SELECT 'Âm thanh & Nhạc cụ', 'am-thanh-nhac-cu', 'headphones', 0, NULL, 4
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `categories` WHERE `slug` = 'am-thanh-nhac-cu' COLLATE utf8mb4_unicode_ci);
UPDATE `categories`
SET `name` = 'Âm thanh & Nhạc cụ', `icon` = 'headphones', `is_system` = 0, `parent_id` = NULL, `display_order` = 4
WHERE `slug` = 'am-thanh-nhac-cu' COLLATE utf8mb4_unicode_ci;

INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`, `parent_id`, `display_order`)
SELECT 'Thời trang', 'thoi-trang', 'shirt', 0, NULL, 5
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `categories` WHERE `slug` = 'thoi-trang' COLLATE utf8mb4_unicode_ci);
UPDATE `categories`
SET `name` = 'Thời trang', `icon` = 'shirt', `is_system` = 0, `parent_id` = NULL, `display_order` = 5
WHERE `slug` = 'thoi-trang' COLLATE utf8mb4_unicode_ci;

INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`, `parent_id`, `display_order`)
SELECT 'Nhà cửa', 'nha-cua-gia-dung', 'home', 0, NULL, 6
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `categories` WHERE `slug` = 'nha-cua-gia-dung' COLLATE utf8mb4_unicode_ci);
UPDATE `categories`
SET `name` = 'Nhà cửa', `icon` = 'home', `is_system` = 0, `parent_id` = NULL, `display_order` = 6
WHERE `slug` = 'nha-cua-gia-dung' COLLATE utf8mb4_unicode_ci;

INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`, `parent_id`, `display_order`)
SELECT 'Xe cộ', 'xe-co', 'car', 0, NULL, 7
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `categories` WHERE `slug` = 'xe-co' COLLATE utf8mb4_unicode_ci);
UPDATE `categories`
SET `name` = 'Xe cộ', `icon` = 'car', `is_system` = 0, `parent_id` = NULL, `display_order` = 7
WHERE `slug` = 'xe-co' COLLATE utf8mb4_unicode_ci;

INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`, `parent_id`, `display_order`)
SELECT 'Thể thao', 'the-thao-da-ngoai', 'dumbbell', 0, NULL, 8
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `categories` WHERE `slug` = 'the-thao-da-ngoai' COLLATE utf8mb4_unicode_ci);
UPDATE `categories`
SET `name` = 'Thể thao', `icon` = 'dumbbell', `is_system` = 0, `parent_id` = NULL, `display_order` = 8
WHERE `slug` = 'the-thao-da-ngoai' COLLATE utf8mb4_unicode_ci;

INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`, `parent_id`, `display_order`)
SELECT 'Sách & Mô hình', 'sach-mo-hinh', 'book-open', 0, NULL, 9
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `categories` WHERE `slug` = 'sach-mo-hinh' COLLATE utf8mb4_unicode_ci);
UPDATE `categories`
SET `name` = 'Sách & Mô hình', `icon` = 'book-open', `is_system` = 0, `parent_id` = NULL, `display_order` = 9
WHERE `slug` = 'sach-mo-hinh' COLLATE utf8mb4_unicode_ci;

INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`, `parent_id`, `display_order`)
SELECT 'Khác', 'khac', 'shapes', 1, NULL, 999
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `categories` WHERE `slug` = 'khac' COLLATE utf8mb4_unicode_ci);
UPDATE `categories`
SET `name` = 'Khác', `icon` = 'shapes', `is_system` = 1, `parent_id` = NULL, `display_order` = 999
WHERE `slug` = 'khac' COLLATE utf8mb4_unicode_ci;

-- ============================================================================
-- 2. SEED & SYNC 41 CHILD CATEGORIES (REUSING 5 V2 SLUGS)
-- ============================================================================

-- 2.1 Công nghệ (5): dien-thoai (V2), laptop, may-tinh-bang, pc-linh-kien, may-anh (V2)
INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`, `parent_id`, `display_order`)
SELECT 'Điện thoại', 'dien-thoai', 'smartphone', 0, p.`id`, 1
FROM `categories` p
WHERE p.`slug` = 'cong-nghe' COLLATE utf8mb4_unicode_ci
  AND NOT EXISTS (SELECT 1 FROM `categories` c WHERE c.`slug` = 'dien-thoai' COLLATE utf8mb4_unicode_ci);
UPDATE `categories` c
JOIN `categories` p ON p.`slug` = 'cong-nghe' COLLATE utf8mb4_unicode_ci
SET c.`name` = 'Điện thoại', c.`icon` = 'smartphone', c.`is_system` = 0, c.`parent_id` = p.`id`, c.`display_order` = 1
WHERE c.`slug` = 'dien-thoai' COLLATE utf8mb4_unicode_ci;

INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`, `parent_id`, `display_order`)
SELECT 'Laptop', 'laptop', 'laptop', 0, p.`id`, 2
FROM `categories` p
WHERE p.`slug` = 'cong-nghe' COLLATE utf8mb4_unicode_ci
  AND NOT EXISTS (SELECT 1 FROM `categories` c WHERE c.`slug` = 'laptop' COLLATE utf8mb4_unicode_ci);
UPDATE `categories` c
JOIN `categories` p ON p.`slug` = 'cong-nghe' COLLATE utf8mb4_unicode_ci
SET c.`name` = 'Laptop', c.`icon` = 'laptop', c.`is_system` = 0, c.`parent_id` = p.`id`, c.`display_order` = 2
WHERE c.`slug` = 'laptop' COLLATE utf8mb4_unicode_ci;

INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`, `parent_id`, `display_order`)
SELECT 'Máy tính bảng', 'may-tinh-bang', 'tablet', 0, p.`id`, 3
FROM `categories` p
WHERE p.`slug` = 'cong-nghe' COLLATE utf8mb4_unicode_ci
  AND NOT EXISTS (SELECT 1 FROM `categories` c WHERE c.`slug` = 'may-tinh-bang' COLLATE utf8mb4_unicode_ci);
UPDATE `categories` c
JOIN `categories` p ON p.`slug` = 'cong-nghe' COLLATE utf8mb4_unicode_ci
SET c.`name` = 'Máy tính bảng', c.`icon` = 'tablet', c.`is_system` = 0, c.`parent_id` = p.`id`, c.`display_order` = 3
WHERE c.`slug` = 'may-tinh-bang' COLLATE utf8mb4_unicode_ci;

INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`, `parent_id`, `display_order`)
SELECT 'PC & Linh kiện', 'pc-linh-kien', 'cpu', 0, p.`id`, 4
FROM `categories` p
WHERE p.`slug` = 'cong-nghe' COLLATE utf8mb4_unicode_ci
  AND NOT EXISTS (SELECT 1 FROM `categories` c WHERE c.`slug` = 'pc-linh-kien' COLLATE utf8mb4_unicode_ci);
UPDATE `categories` c
JOIN `categories` p ON p.`slug` = 'cong-nghe' COLLATE utf8mb4_unicode_ci
SET c.`name` = 'PC & Linh kiện', c.`icon` = 'cpu', c.`is_system` = 0, c.`parent_id` = p.`id`, c.`display_order` = 4
WHERE c.`slug` = 'pc-linh-kien' COLLATE utf8mb4_unicode_ci;

INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`, `parent_id`, `display_order`)
SELECT 'Máy ảnh', 'may-anh', 'camera', 0, p.`id`, 5
FROM `categories` p
WHERE p.`slug` = 'cong-nghe' COLLATE utf8mb4_unicode_ci
  AND NOT EXISTS (SELECT 1 FROM `categories` c WHERE c.`slug` = 'may-anh' COLLATE utf8mb4_unicode_ci);
UPDATE `categories` c
JOIN `categories` p ON p.`slug` = 'cong-nghe' COLLATE utf8mb4_unicode_ci
SET c.`name` = 'Máy ảnh', c.`icon` = 'camera', c.`is_system` = 0, c.`parent_id` = p.`id`, c.`display_order` = 5
WHERE c.`slug` = 'may-anh' COLLATE utf8mb4_unicode_ci;

-- 2.2 Đồng hồ & Trang sức (4): dong-ho (V2), dong-ho-co, trang-suc, da-quy
INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`, `parent_id`, `display_order`)
SELECT 'Đồng hồ', 'dong-ho', 'watch', 0, p.`id`, 1
FROM `categories` p
WHERE p.`slug` = 'dong-ho-trang-suc' COLLATE utf8mb4_unicode_ci
  AND NOT EXISTS (SELECT 1 FROM `categories` c WHERE c.`slug` = 'dong-ho' COLLATE utf8mb4_unicode_ci);
UPDATE `categories` c
JOIN `categories` p ON p.`slug` = 'dong-ho-trang-suc' COLLATE utf8mb4_unicode_ci
SET c.`name` = 'Đồng hồ', c.`icon` = 'watch', c.`is_system` = 0, c.`parent_id` = p.`id`, c.`display_order` = 1
WHERE c.`slug` = 'dong-ho' COLLATE utf8mb4_unicode_ci;

INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`, `parent_id`, `display_order`)
SELECT 'Đồng hồ cổ', 'dong-ho-co', 'clock', 0, p.`id`, 2
FROM `categories` p
WHERE p.`slug` = 'dong-ho-trang-suc' COLLATE utf8mb4_unicode_ci
  AND NOT EXISTS (SELECT 1 FROM `categories` c WHERE c.`slug` = 'dong-ho-co' COLLATE utf8mb4_unicode_ci);
UPDATE `categories` c
JOIN `categories` p ON p.`slug` = 'dong-ho-trang-suc' COLLATE utf8mb4_unicode_ci
SET c.`name` = 'Đồng hồ cổ', c.`icon` = 'clock', c.`is_system` = 0, c.`parent_id` = p.`id`, c.`display_order` = 2
WHERE c.`slug` = 'dong-ho-co' COLLATE utf8mb4_unicode_ci;

INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`, `parent_id`, `display_order`)
SELECT 'Trang sức', 'trang-suc', 'gem', 0, p.`id`, 3
FROM `categories` p
WHERE p.`slug` = 'dong-ho-trang-suc' COLLATE utf8mb4_unicode_ci
  AND NOT EXISTS (SELECT 1 FROM `categories` c WHERE c.`slug` = 'trang-suc' COLLATE utf8mb4_unicode_ci);
UPDATE `categories` c
JOIN `categories` p ON p.`slug` = 'dong-ho-trang-suc' COLLATE utf8mb4_unicode_ci
SET c.`name` = 'Trang sức', c.`icon` = 'gem', c.`is_system` = 0, c.`parent_id` = p.`id`, c.`display_order` = 3
WHERE c.`slug` = 'trang-suc' COLLATE utf8mb4_unicode_ci;

INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`, `parent_id`, `display_order`)
SELECT 'Đá quý', 'da-quy', 'sparkles', 0, p.`id`, 4
FROM `categories` p
WHERE p.`slug` = 'dong-ho-trang-suc' COLLATE utf8mb4_unicode_ci
  AND NOT EXISTS (SELECT 1 FROM `categories` c WHERE c.`slug` = 'da-quy' COLLATE utf8mb4_unicode_ci);
UPDATE `categories` c
JOIN `categories` p ON p.`slug` = 'dong-ho-trang-suc' COLLATE utf8mb4_unicode_ci
SET c.`name` = 'Đá quý', c.`icon` = 'sparkles', c.`is_system` = 0, c.`parent_id` = p.`id`, c.`display_order` = 4
WHERE c.`slug` = 'da-quy' COLLATE utf8mb4_unicode_ci;

-- 2.3 Đồ cổ & Sưu tầm (6): do-suu-tam (V2), do-co, tranh-tuong, gom-su, tien-xu-tem, the-bai-tcg
INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`, `parent_id`, `display_order`)
SELECT 'Đồ sưu tầm', 'do-suu-tam', 'gem', 0, p.`id`, 1
FROM `categories` p
WHERE p.`slug` = 'do-co-suu-tam' COLLATE utf8mb4_unicode_ci
  AND NOT EXISTS (SELECT 1 FROM `categories` c WHERE c.`slug` = 'do-suu-tam' COLLATE utf8mb4_unicode_ci);
UPDATE `categories` c
JOIN `categories` p ON p.`slug` = 'do-co-suu-tam' COLLATE utf8mb4_unicode_ci
SET c.`name` = 'Đồ sưu tầm', c.`icon` = 'gem', c.`is_system` = 0, c.`parent_id` = p.`id`, c.`display_order` = 1
WHERE c.`slug` = 'do-suu-tam' COLLATE utf8mb4_unicode_ci;

INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`, `parent_id`, `display_order`)
SELECT 'Đồ cổ', 'do-co', 'landmark', 0, p.`id`, 2
FROM `categories` p
WHERE p.`slug` = 'do-co-suu-tam' COLLATE utf8mb4_unicode_ci
  AND NOT EXISTS (SELECT 1 FROM `categories` c WHERE c.`slug` = 'do-co' COLLATE utf8mb4_unicode_ci);
UPDATE `categories` c
JOIN `categories` p ON p.`slug` = 'do-co-suu-tam' COLLATE utf8mb4_unicode_ci
SET c.`name` = 'Đồ cổ', c.`icon` = 'landmark', c.`is_system` = 0, c.`parent_id` = p.`id`, c.`display_order` = 2
WHERE c.`slug` = 'do-co' COLLATE utf8mb4_unicode_ci;

INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`, `parent_id`, `display_order`)
SELECT 'Tranh & Tượng', 'tranh-tuong', 'palette', 0, p.`id`, 3
FROM `categories` p
WHERE p.`slug` = 'do-co-suu-tam' COLLATE utf8mb4_unicode_ci
  AND NOT EXISTS (SELECT 1 FROM `categories` c WHERE c.`slug` = 'tranh-tuong' COLLATE utf8mb4_unicode_ci);
UPDATE `categories` c
JOIN `categories` p ON p.`slug` = 'do-co-suu-tam' COLLATE utf8mb4_unicode_ci
SET c.`name` = 'Tranh & Tượng', c.`icon` = 'palette', c.`is_system` = 0, c.`parent_id` = p.`id`, c.`display_order` = 3
WHERE c.`slug` = 'tranh-tuong' COLLATE utf8mb4_unicode_ci;

INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`, `parent_id`, `display_order`)
SELECT 'Gốm sứ', 'gom-su', 'amphora', 0, p.`id`, 4
FROM `categories` p
WHERE p.`slug` = 'do-co-suu-tam' COLLATE utf8mb4_unicode_ci
  AND NOT EXISTS (SELECT 1 FROM `categories` c WHERE c.`slug` = 'gom-su' COLLATE utf8mb4_unicode_ci);
UPDATE `categories` c
JOIN `categories` p ON p.`slug` = 'do-co-suu-tam' COLLATE utf8mb4_unicode_ci
SET c.`name` = 'Gốm sứ', c.`icon` = 'amphora', c.`is_system` = 0, c.`parent_id` = p.`id`, c.`display_order` = 4
WHERE c.`slug` = 'gom-su' COLLATE utf8mb4_unicode_ci;

INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`, `parent_id`, `display_order`)
SELECT 'Tiền xu & Tem', 'tien-xu-tem', 'coins', 0, p.`id`, 5
FROM `categories` p
WHERE p.`slug` = 'do-co-suu-tam' COLLATE utf8mb4_unicode_ci
  AND NOT EXISTS (SELECT 1 FROM `categories` c WHERE c.`slug` = 'tien-xu-tem' COLLATE utf8mb4_unicode_ci);
UPDATE `categories` c
JOIN `categories` p ON p.`slug` = 'do-co-suu-tam' COLLATE utf8mb4_unicode_ci
SET c.`name` = 'Tiền xu & Tem', c.`icon` = 'coins', c.`is_system` = 0, c.`parent_id` = p.`id`, c.`display_order` = 5
WHERE c.`slug` = 'tien-xu-tem' COLLATE utf8mb4_unicode_ci;

INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`, `parent_id`, `display_order`)
SELECT 'Thẻ bài TCG', 'the-bai-tcg', 'layers', 0, p.`id`, 6
FROM `categories` p
WHERE p.`slug` = 'do-co-suu-tam' COLLATE utf8mb4_unicode_ci
  AND NOT EXISTS (SELECT 1 FROM `categories` c WHERE c.`slug` = 'the-bai-tcg' COLLATE utf8mb4_unicode_ci);
UPDATE `categories` c
JOIN `categories` p ON p.`slug` = 'do-co-suu-tam' COLLATE utf8mb4_unicode_ci
SET c.`name` = 'Thẻ bài TCG', c.`icon` = 'layers', c.`is_system` = 0, c.`parent_id` = p.`id`, c.`display_order` = 6
WHERE c.`slug` = 'the-bai-tcg' COLLATE utf8mb4_unicode_ci;

-- 2.4 Âm thanh & Nhạc cụ (5): tai-nghe, loa-ampli, dia-than, guitar-piano, micro-thu-am
INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`, `parent_id`, `display_order`)
SELECT 'Tai nghe', 'tai-nghe', 'headphones', 0, p.`id`, 1
FROM `categories` p
WHERE p.`slug` = 'am-thanh-nhac-cu' COLLATE utf8mb4_unicode_ci
  AND NOT EXISTS (SELECT 1 FROM `categories` c WHERE c.`slug` = 'tai-nghe' COLLATE utf8mb4_unicode_ci);
UPDATE `categories` c
JOIN `categories` p ON p.`slug` = 'am-thanh-nhac-cu' COLLATE utf8mb4_unicode_ci
SET c.`name` = 'Tai nghe', c.`icon` = 'headphones', c.`is_system` = 0, c.`parent_id` = p.`id`, c.`display_order` = 1
WHERE c.`slug` = 'tai-nghe' COLLATE utf8mb4_unicode_ci;

INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`, `parent_id`, `display_order`)
SELECT 'Loa & Ampli', 'loa-ampli', 'speaker', 0, p.`id`, 2
FROM `categories` p
WHERE p.`slug` = 'am-thanh-nhac-cu' COLLATE utf8mb4_unicode_ci
  AND NOT EXISTS (SELECT 1 FROM `categories` c WHERE c.`slug` = 'loa-ampli' COLLATE utf8mb4_unicode_ci);
UPDATE `categories` c
JOIN `categories` p ON p.`slug` = 'am-thanh-nhac-cu' COLLATE utf8mb4_unicode_ci
SET c.`name` = 'Loa & Ampli', c.`icon` = 'speaker', c.`is_system` = 0, c.`parent_id` = p.`id`, c.`display_order` = 2
WHERE c.`slug` = 'loa-ampli' COLLATE utf8mb4_unicode_ci;

INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`, `parent_id`, `display_order`)
SELECT 'Đĩa than', 'dia-than', 'disc', 0, p.`id`, 3
FROM `categories` p
WHERE p.`slug` = 'am-thanh-nhac-cu' COLLATE utf8mb4_unicode_ci
  AND NOT EXISTS (SELECT 1 FROM `categories` c WHERE c.`slug` = 'dia-than' COLLATE utf8mb4_unicode_ci);
UPDATE `categories` c
JOIN `categories` p ON p.`slug` = 'am-thanh-nhac-cu' COLLATE utf8mb4_unicode_ci
SET c.`name` = 'Đĩa than', c.`icon` = 'disc', c.`is_system` = 0, c.`parent_id` = p.`id`, c.`display_order` = 3
WHERE c.`slug` = 'dia-than' COLLATE utf8mb4_unicode_ci;

INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`, `parent_id`, `display_order`)
SELECT 'Guitar & Piano', 'guitar-piano', 'guitar', 0, p.`id`, 4
FROM `categories` p
WHERE p.`slug` = 'am-thanh-nhac-cu' COLLATE utf8mb4_unicode_ci
  AND NOT EXISTS (SELECT 1 FROM `categories` c WHERE c.`slug` = 'guitar-piano' COLLATE utf8mb4_unicode_ci);
UPDATE `categories` c
JOIN `categories` p ON p.`slug` = 'am-thanh-nhac-cu' COLLATE utf8mb4_unicode_ci
SET c.`name` = 'Guitar & Piano', c.`icon` = 'guitar', c.`is_system` = 0, c.`parent_id` = p.`id`, c.`display_order` = 4
WHERE c.`slug` = 'guitar-piano' COLLATE utf8mb4_unicode_ci;

INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`, `parent_id`, `display_order`)
SELECT 'Micro & Thu âm', 'micro-thu-am', 'mic', 0, p.`id`, 5
FROM `categories` p
WHERE p.`slug` = 'am-thanh-nhac-cu' COLLATE utf8mb4_unicode_ci
  AND NOT EXISTS (SELECT 1 FROM `categories` c WHERE c.`slug` = 'micro-thu-am' COLLATE utf8mb4_unicode_ci);
UPDATE `categories` c
JOIN `categories` p ON p.`slug` = 'am-thanh-nhac-cu' COLLATE utf8mb4_unicode_ci
SET c.`name` = 'Micro & Thu âm', c.`icon` = 'mic', c.`is_system` = 0, c.`parent_id` = p.`id`, c.`display_order` = 5
WHERE c.`slug` = 'micro-thu-am' COLLATE utf8mb4_unicode_ci;

-- 2.5 Thời trang (5): quan-ao, giay-sneaker, tui-xach-vi, kinh-mat, nuoc-hoa
INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`, `parent_id`, `display_order`)
SELECT 'Quần áo', 'quan-ao', 'shirt', 0, p.`id`, 1
FROM `categories` p
WHERE p.`slug` = 'thoi-trang' COLLATE utf8mb4_unicode_ci
  AND NOT EXISTS (SELECT 1 FROM `categories` c WHERE c.`slug` = 'quan-ao' COLLATE utf8mb4_unicode_ci);
UPDATE `categories` c
JOIN `categories` p ON p.`slug` = 'thoi-trang' COLLATE utf8mb4_unicode_ci
SET c.`name` = 'Quần áo', c.`icon` = 'shirt', c.`is_system` = 0, c.`parent_id` = p.`id`, c.`display_order` = 1
WHERE c.`slug` = 'quan-ao' COLLATE utf8mb4_unicode_ci;

INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`, `parent_id`, `display_order`)
SELECT 'Giày & Sneaker', 'giay-sneaker', 'footprints', 0, p.`id`, 2
FROM `categories` p
WHERE p.`slug` = 'thoi-trang' COLLATE utf8mb4_unicode_ci
  AND NOT EXISTS (SELECT 1 FROM `categories` c WHERE c.`slug` = 'giay-sneaker' COLLATE utf8mb4_unicode_ci);
UPDATE `categories` c
JOIN `categories` p ON p.`slug` = 'thoi-trang' COLLATE utf8mb4_unicode_ci
SET c.`name` = 'Giày & Sneaker', c.`icon` = 'footprints', c.`is_system` = 0, c.`parent_id` = p.`id`, c.`display_order` = 2
WHERE c.`slug` = 'giay-sneaker' COLLATE utf8mb4_unicode_ci;

INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`, `parent_id`, `display_order`)
SELECT 'Túi xách & Ví', 'tui-xach-vi', 'shopping-bag', 0, p.`id`, 3
FROM `categories` p
WHERE p.`slug` = 'thoi-trang' COLLATE utf8mb4_unicode_ci
  AND NOT EXISTS (SELECT 1 FROM `categories` c WHERE c.`slug` = 'tui-xach-vi' COLLATE utf8mb4_unicode_ci);
UPDATE `categories` c
JOIN `categories` p ON p.`slug` = 'thoi-trang' COLLATE utf8mb4_unicode_ci
SET c.`name` = 'Túi xách & Ví', c.`icon` = 'shopping-bag', c.`is_system` = 0, c.`parent_id` = p.`id`, c.`display_order` = 3
WHERE c.`slug` = 'tui-xach-vi' COLLATE utf8mb4_unicode_ci;

INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`, `parent_id`, `display_order`)
SELECT 'Kính mắt', 'kinh-mat', 'glasses', 0, p.`id`, 4
FROM `categories` p
WHERE p.`slug` = 'thoi-trang' COLLATE utf8mb4_unicode_ci
  AND NOT EXISTS (SELECT 1 FROM `categories` c WHERE c.`slug` = 'kinh-mat' COLLATE utf8mb4_unicode_ci);
UPDATE `categories` c
JOIN `categories` p ON p.`slug` = 'thoi-trang' COLLATE utf8mb4_unicode_ci
SET c.`name` = 'Kính mắt', c.`icon` = 'glasses', c.`is_system` = 0, c.`parent_id` = p.`id`, c.`display_order` = 4
WHERE c.`slug` = 'kinh-mat' COLLATE utf8mb4_unicode_ci;

INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`, `parent_id`, `display_order`)
SELECT 'Nước hoa', 'nuoc-hoa', 'sparkles', 0, p.`id`, 5
FROM `categories` p
WHERE p.`slug` = 'thoi-trang' COLLATE utf8mb4_unicode_ci
  AND NOT EXISTS (SELECT 1 FROM `categories` c WHERE c.`slug` = 'nuoc-hoa' COLLATE utf8mb4_unicode_ci);
UPDATE `categories` c
JOIN `categories` p ON p.`slug` = 'thoi-trang' COLLATE utf8mb4_unicode_ci
SET c.`name` = 'Nước hoa', c.`icon` = 'sparkles', c.`is_system` = 0, c.`parent_id` = p.`id`, c.`display_order` = 5
WHERE c.`slug` = 'nuoc-hoa' COLLATE utf8mb4_unicode_ci;

-- 2.6 Nhà cửa (4): noi-that-go, den-trang-tri, do-nha-bep, dung-cu-diy
INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`, `parent_id`, `display_order`)
SELECT 'Nội thất gỗ', 'noi-that-go', 'armchair', 0, p.`id`, 1
FROM `categories` p
WHERE p.`slug` = 'nha-cua-gia-dung' COLLATE utf8mb4_unicode_ci
  AND NOT EXISTS (SELECT 1 FROM `categories` c WHERE c.`slug` = 'noi-that-go' COLLATE utf8mb4_unicode_ci);
UPDATE `categories` c
JOIN `categories` p ON p.`slug` = 'nha-cua-gia-dung' COLLATE utf8mb4_unicode_ci
SET c.`name` = 'Nội thất gỗ', c.`icon` = 'armchair', c.`is_system` = 0, c.`parent_id` = p.`id`, c.`display_order` = 1
WHERE c.`slug` = 'noi-that-go' COLLATE utf8mb4_unicode_ci;

INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`, `parent_id`, `display_order`)
SELECT 'Đèn trang trí', 'den-trang-tri', 'lamp', 0, p.`id`, 2
FROM `categories` p
WHERE p.`slug` = 'nha-cua-gia-dung' COLLATE utf8mb4_unicode_ci
  AND NOT EXISTS (SELECT 1 FROM `categories` c WHERE c.`slug` = 'den-trang-tri' COLLATE utf8mb4_unicode_ci);
UPDATE `categories` c
JOIN `categories` p ON p.`slug` = 'nha-cua-gia-dung' COLLATE utf8mb4_unicode_ci
SET c.`name` = 'Đèn trang trí', c.`icon` = 'lamp', c.`is_system` = 0, c.`parent_id` = p.`id`, c.`display_order` = 2
WHERE c.`slug` = 'den-trang-tri' COLLATE utf8mb4_unicode_ci;

INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`, `parent_id`, `display_order`)
SELECT 'Đồ nhà bếp', 'do-nha-bep', 'utensils', 0, p.`id`, 3
FROM `categories` p
WHERE p.`slug` = 'nha-cua-gia-dung' COLLATE utf8mb4_unicode_ci
  AND NOT EXISTS (SELECT 1 FROM `categories` c WHERE c.`slug` = 'do-nha-bep' COLLATE utf8mb4_unicode_ci);
UPDATE `categories` c
JOIN `categories` p ON p.`slug` = 'nha-cua-gia-dung' COLLATE utf8mb4_unicode_ci
SET c.`name` = 'Đồ nhà bếp', c.`icon` = 'utensils', c.`is_system` = 0, c.`parent_id` = p.`id`, c.`display_order` = 3
WHERE c.`slug` = 'do-nha-bep' COLLATE utf8mb4_unicode_ci;

INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`, `parent_id`, `display_order`)
SELECT 'Dụng cụ DIY', 'dung-cu-diy', 'wrench', 0, p.`id`, 4
FROM `categories` p
WHERE p.`slug` = 'nha-cua-gia-dung' COLLATE utf8mb4_unicode_ci
  AND NOT EXISTS (SELECT 1 FROM `categories` c WHERE c.`slug` = 'dung-cu-diy' COLLATE utf8mb4_unicode_ci);
UPDATE `categories` c
JOIN `categories` p ON p.`slug` = 'nha-cua-gia-dung' COLLATE utf8mb4_unicode_ci
SET c.`name` = 'Dụng cụ DIY', c.`icon` = 'wrench', c.`is_system` = 0, c.`parent_id` = p.`id`, c.`display_order` = 4
WHERE c.`slug` = 'dung-cu-diy' COLLATE utf8mb4_unicode_ci;

-- 2.7 Xe cộ (4): o-to, xe-may, xe-dap, phu-tung-xe
INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`, `parent_id`, `display_order`)
SELECT 'Ô tô', 'o-to', 'car', 0, p.`id`, 1
FROM `categories` p
WHERE p.`slug` = 'xe-co' COLLATE utf8mb4_unicode_ci
  AND NOT EXISTS (SELECT 1 FROM `categories` c WHERE c.`slug` = 'o-to' COLLATE utf8mb4_unicode_ci);
UPDATE `categories` c
JOIN `categories` p ON p.`slug` = 'xe-co' COLLATE utf8mb4_unicode_ci
SET c.`name` = 'Ô tô', c.`icon` = 'car', c.`is_system` = 0, c.`parent_id` = p.`id`, c.`display_order` = 1
WHERE c.`slug` = 'o-to' COLLATE utf8mb4_unicode_ci;

INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`, `parent_id`, `display_order`)
SELECT 'Xe máy', 'xe-may', 'bike', 0, p.`id`, 2
FROM `categories` p
WHERE p.`slug` = 'xe-co' COLLATE utf8mb4_unicode_ci
  AND NOT EXISTS (SELECT 1 FROM `categories` c WHERE c.`slug` = 'xe-may' COLLATE utf8mb4_unicode_ci);
UPDATE `categories` c
JOIN `categories` p ON p.`slug` = 'xe-co' COLLATE utf8mb4_unicode_ci
SET c.`name` = 'Xe máy', c.`icon` = 'bike', c.`is_system` = 0, c.`parent_id` = p.`id`, c.`display_order` = 2
WHERE c.`slug` = 'xe-may' COLLATE utf8mb4_unicode_ci;

INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`, `parent_id`, `display_order`)
SELECT 'Xe đạp', 'xe-dap', 'bike', 0, p.`id`, 3
FROM `categories` p
WHERE p.`slug` = 'xe-co' COLLATE utf8mb4_unicode_ci
  AND NOT EXISTS (SELECT 1 FROM `categories` c WHERE c.`slug` = 'xe-dap' COLLATE utf8mb4_unicode_ci);
UPDATE `categories` c
JOIN `categories` p ON p.`slug` = 'xe-co' COLLATE utf8mb4_unicode_ci
SET c.`name` = 'Xe đạp', c.`icon` = 'bike', c.`is_system` = 0, c.`parent_id` = p.`id`, c.`display_order` = 3
WHERE c.`slug` = 'xe-dap' COLLATE utf8mb4_unicode_ci;

INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`, `parent_id`, `display_order`)
SELECT 'Phụ tùng xe', 'phu-tung-xe', 'cog', 0, p.`id`, 4
FROM `categories` p
WHERE p.`slug` = 'xe-co' COLLATE utf8mb4_unicode_ci
  AND NOT EXISTS (SELECT 1 FROM `categories` c WHERE c.`slug` = 'phu-tung-xe' COLLATE utf8mb4_unicode_ci);
UPDATE `categories` c
JOIN `categories` p ON p.`slug` = 'xe-co' COLLATE utf8mb4_unicode_ci
SET c.`name` = 'Phụ tùng xe', c.`icon` = 'cog', c.`is_system` = 0, c.`parent_id` = p.`id`, c.`display_order` = 4
WHERE c.`slug` = 'phu-tung-xe' COLLATE utf8mb4_unicode_ci;

-- 2.8 Thể thao (4): tap-gym, cam-trai, bong-vot, cau-ca
INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`, `parent_id`, `display_order`)
SELECT 'Tập gym', 'tap-gym', 'dumbbell', 0, p.`id`, 1
FROM `categories` p
WHERE p.`slug` = 'the-thao-da-ngoai' COLLATE utf8mb4_unicode_ci
  AND NOT EXISTS (SELECT 1 FROM `categories` c WHERE c.`slug` = 'tap-gym' COLLATE utf8mb4_unicode_ci);
UPDATE `categories` c
JOIN `categories` p ON p.`slug` = 'the-thao-da-ngoai' COLLATE utf8mb4_unicode_ci
SET c.`name` = 'Tập gym', c.`icon` = 'dumbbell', c.`is_system` = 0, c.`parent_id` = p.`id`, c.`display_order` = 1
WHERE c.`slug` = 'tap-gym' COLLATE utf8mb4_unicode_ci;

INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`, `parent_id`, `display_order`)
SELECT 'Cắm trại', 'cam-trai', 'tent', 0, p.`id`, 2
FROM `categories` p
WHERE p.`slug` = 'the-thao-da-ngoai' COLLATE utf8mb4_unicode_ci
  AND NOT EXISTS (SELECT 1 FROM `categories` c WHERE c.`slug` = 'cam-trai' COLLATE utf8mb4_unicode_ci);
UPDATE `categories` c
JOIN `categories` p ON p.`slug` = 'the-thao-da-ngoai' COLLATE utf8mb4_unicode_ci
SET c.`name` = 'Cắm trại', c.`icon` = 'tent', c.`is_system` = 0, c.`parent_id` = p.`id`, c.`display_order` = 2
WHERE c.`slug` = 'cam-trai' COLLATE utf8mb4_unicode_ci;

INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`, `parent_id`, `display_order`)
SELECT 'Bóng & Vợt', 'bong-vot', 'trophy', 0, p.`id`, 3
FROM `categories` p
WHERE p.`slug` = 'the-thao-da-ngoai' COLLATE utf8mb4_unicode_ci
  AND NOT EXISTS (SELECT 1 FROM `categories` c WHERE c.`slug` = 'bong-vot' COLLATE utf8mb4_unicode_ci);
UPDATE `categories` c
JOIN `categories` p ON p.`slug` = 'the-thao-da-ngoai' COLLATE utf8mb4_unicode_ci
SET c.`name` = 'Bóng & Vợt', c.`icon` = 'trophy', c.`is_system` = 0, c.`parent_id` = p.`id`, c.`display_order` = 3
WHERE c.`slug` = 'bong-vot' COLLATE utf8mb4_unicode_ci;

INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`, `parent_id`, `display_order`)
SELECT 'Câu cá', 'cau-ca', 'fish', 0, p.`id`, 4
FROM `categories` p
WHERE p.`slug` = 'the-thao-da-ngoai' COLLATE utf8mb4_unicode_ci
  AND NOT EXISTS (SELECT 1 FROM `categories` c WHERE c.`slug` = 'cau-ca' COLLATE utf8mb4_unicode_ci);
UPDATE `categories` c
JOIN `categories` p ON p.`slug` = 'the-thao-da-ngoai' COLLATE utf8mb4_unicode_ci
SET c.`name` = 'Câu cá', c.`icon` = 'fish', c.`is_system` = 0, c.`parent_id` = p.`id`, c.`display_order` = 4
WHERE c.`slug` = 'cau-ca' COLLATE utf8mb4_unicode_ci;

-- 2.9 Sách & Mô hình (4): sach (V2), truyen-tranh, figure-statue, lego-board-game
INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`, `parent_id`, `display_order`)
SELECT 'Sách', 'sach', 'book-open', 0, p.`id`, 1
FROM `categories` p
WHERE p.`slug` = 'sach-mo-hinh' COLLATE utf8mb4_unicode_ci
  AND NOT EXISTS (SELECT 1 FROM `categories` c WHERE c.`slug` = 'sach' COLLATE utf8mb4_unicode_ci);
UPDATE `categories` c
JOIN `categories` p ON p.`slug` = 'sach-mo-hinh' COLLATE utf8mb4_unicode_ci
SET c.`name` = 'Sách', c.`icon` = 'book-open', c.`is_system` = 0, c.`parent_id` = p.`id`, c.`display_order` = 1
WHERE c.`slug` = 'sach' COLLATE utf8mb4_unicode_ci;

INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`, `parent_id`, `display_order`)
SELECT 'Truyện tranh', 'truyen-tranh', 'book-marked', 0, p.`id`, 2
FROM `categories` p
WHERE p.`slug` = 'sach-mo-hinh' COLLATE utf8mb4_unicode_ci
  AND NOT EXISTS (SELECT 1 FROM `categories` c WHERE c.`slug` = 'truyen-tranh' COLLATE utf8mb4_unicode_ci);
UPDATE `categories` c
JOIN `categories` p ON p.`slug` = 'sach-mo-hinh' COLLATE utf8mb4_unicode_ci
SET c.`name` = 'Truyện tranh', c.`icon` = 'book-marked', c.`is_system` = 0, c.`parent_id` = p.`id`, c.`display_order` = 2
WHERE c.`slug` = 'truyen-tranh' COLLATE utf8mb4_unicode_ci;

INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`, `parent_id`, `display_order`)
SELECT 'Figure & Statue', 'figure-statue', 'box', 0, p.`id`, 3
FROM `categories` p
WHERE p.`slug` = 'sach-mo-hinh' COLLATE utf8mb4_unicode_ci
  AND NOT EXISTS (SELECT 1 FROM `categories` c WHERE c.`slug` = 'figure-statue' COLLATE utf8mb4_unicode_ci);
UPDATE `categories` c
JOIN `categories` p ON p.`slug` = 'sach-mo-hinh' COLLATE utf8mb4_unicode_ci
SET c.`name` = 'Figure & Statue', c.`icon` = 'box', c.`is_system` = 0, c.`parent_id` = p.`id`, c.`display_order` = 3
WHERE c.`slug` = 'figure-statue' COLLATE utf8mb4_unicode_ci;

INSERT INTO `categories` (`name`, `slug`, `icon`, `is_system`, `parent_id`, `display_order`)
SELECT 'Lego & Board game', 'lego-board-game', 'puzzle', 0, p.`id`, 4
FROM `categories` p
WHERE p.`slug` = 'sach-mo-hinh' COLLATE utf8mb4_unicode_ci
  AND NOT EXISTS (SELECT 1 FROM `categories` c WHERE c.`slug` = 'lego-board-game' COLLATE utf8mb4_unicode_ci);
UPDATE `categories` c
JOIN `categories` p ON p.`slug` = 'sach-mo-hinh' COLLATE utf8mb4_unicode_ci
SET c.`name` = 'Lego & Board game', c.`icon` = 'puzzle', c.`is_system` = 0, c.`parent_id` = p.`id`, c.`display_order` = 4
WHERE c.`slug` = 'lego-board-game' COLLATE utf8mb4_unicode_ci;

-- ============================================================================
-- 3. MIGRATE EXISTING PRODUCTS ON PARENT "thoi-trang" TO LEAF CHILD CATEGORIES
-- ============================================================================

UPDATE `products` pr
JOIN `categories` c_old ON pr.`category_id` = c_old.`id` AND c_old.`slug` = 'thoi-trang' COLLATE utf8mb4_unicode_ci
JOIN `categories` c_new ON c_new.`slug` = 'giay-sneaker' COLLATE utf8mb4_unicode_ci
SET pr.`category_id` = c_new.`id`
WHERE LOWER(pr.`title`) LIKE '%giày%' COLLATE utf8mb4_unicode_ci
   OR LOWER(pr.`title`) LIKE '%giay%' COLLATE utf8mb4_unicode_ci
   OR LOWER(pr.`title`) LIKE '%sneaker%' COLLATE utf8mb4_unicode_ci
   OR LOWER(pr.`title`) LIKE '%jordan%' COLLATE utf8mb4_unicode_ci
   OR LOWER(pr.`title`) LIKE '%boot%' COLLATE utf8mb4_unicode_ci;

UPDATE `products` pr
JOIN `categories` c_old ON pr.`category_id` = c_old.`id` AND c_old.`slug` = 'thoi-trang' COLLATE utf8mb4_unicode_ci
JOIN `categories` c_new ON c_new.`slug` = 'tui-xach-vi' COLLATE utf8mb4_unicode_ci
SET pr.`category_id` = c_new.`id`
WHERE LOWER(pr.`title`) LIKE '%túi%' COLLATE utf8mb4_unicode_ci
   OR LOWER(pr.`title`) LIKE '%tui%' COLLATE utf8mb4_unicode_ci
   OR LOWER(pr.`title`) LIKE '%ví %' COLLATE utf8mb4_unicode_ci
   OR LOWER(pr.`title`) LIKE '%balo%' COLLATE utf8mb4_unicode_ci
   OR LOWER(pr.`title`) LIKE '%bag%' COLLATE utf8mb4_unicode_ci;

UPDATE `products` pr
JOIN `categories` c_old ON pr.`category_id` = c_old.`id` AND c_old.`slug` = 'thoi-trang' COLLATE utf8mb4_unicode_ci
JOIN `categories` c_new ON c_new.`slug` = 'kinh-mat' COLLATE utf8mb4_unicode_ci
SET pr.`category_id` = c_new.`id`
WHERE LOWER(pr.`title`) LIKE '%kính%' COLLATE utf8mb4_unicode_ci
   OR LOWER(pr.`title`) LIKE '%kinh%' COLLATE utf8mb4_unicode_ci
   OR LOWER(pr.`title`) LIKE '%glasses%' COLLATE utf8mb4_unicode_ci;

UPDATE `products` pr
JOIN `categories` c_old ON pr.`category_id` = c_old.`id` AND c_old.`slug` = 'thoi-trang' COLLATE utf8mb4_unicode_ci
JOIN `categories` c_new ON c_new.`slug` = 'nuoc-hoa' COLLATE utf8mb4_unicode_ci
SET pr.`category_id` = c_new.`id`
WHERE LOWER(pr.`title`) LIKE '%nước hoa%' COLLATE utf8mb4_unicode_ci
   OR LOWER(pr.`title`) LIKE '%nuoc hoa%' COLLATE utf8mb4_unicode_ci
   OR LOWER(pr.`title`) LIKE '%perfume%' COLLATE utf8mb4_unicode_ci;

UPDATE `products` pr
JOIN `categories` c_old ON pr.`category_id` = c_old.`id` AND c_old.`slug` = 'thoi-trang' COLLATE utf8mb4_unicode_ci
JOIN `categories` c_new ON c_new.`slug` = 'quan-ao' COLLATE utf8mb4_unicode_ci
SET pr.`category_id` = c_new.`id`;
