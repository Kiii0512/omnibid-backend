-- V2__seed_data.sql
-- Non-sensitive seed data only. Initial ADMIN account is bootstrapped by AdminBootstrapInitializer
-- using the ADMIN_INITIAL_PASSWORD environment variable (never hardcoded in SQL migrations).

-- Danh mục mẫu (icon là tên icon trong thư viện lucide-react)
INSERT INTO `categories` (`name`, `slug`, `icon`) VALUES
('Đồng hồ', 'dong-ho', 'watch'),
('Máy ảnh', 'may-anh', 'camera'),
('Điện thoại', 'dien-thoai', 'smartphone'),
('Sách', 'sach', 'book-open'),
('Đồ sưu tầm', 'do-suu-tam', 'gem'),
('Thời trang', 'thoi-trang', 'shirt');
