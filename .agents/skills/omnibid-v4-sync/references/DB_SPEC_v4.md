# DB_SPEC_v4 — Cơ sở dữ liệu (trích 04_ThietKe_Omnibid_v4, Chương 3 & Phụ lục A)

Script chuẩn: `sql/V1__init_schema.sql`, `sql/V2__seed_data.sql` (trích nguyên văn Phụ lục A). Sao chép **nguyên văn** sang
`src/main/resources/db/migration/` — không tự ý sửa tên cột, kiểu, ràng buộc. Nếu chạy Flyway trên MySQL thật mà script lỗi,
sửa tối thiểu và ghi rõ vào `docs/v4/PROGRESS.md` (đây là việc nhóm được giao kiểm chứng, CHANGELOG mục b).

## 1. 10 bảng (và chỉ 10 bảng)
`users, categories, products, product_images, auctions, bids, orders, payments, notifications, reports`

Bảng phải **bỏ** so với mã hiện tại: `watchlists`, `shipments`, `shipment_events`, `audit_logs`.

## 2. Quy ước kiểu (mục 3.4)
| DB | Java | Ghi chú |
|---|---|---|
| BIGINT | Long | mọi PK/FK; entity hiện dùng FK dạng `Long xxxId` — **giữ nguyên cách này**, không cần đổi sang `@ManyToOne` |
| DECIMAL(15,0) | BigDecimal scale 0 | `@Column(precision = 15, scale = 0)`; DTO/JSON là số nguyên VND; Bean Validation `@Digits(integer = 15, fraction = 0)` + `@Positive` |
| DATETIME(3) | `java.time.Instant` | Lưu UTC. Bỏ hoàn toàn `LocalDateTime` khỏi entity/service/DTO |
| ENUM | Java enum `@Enumerated(EnumType.STRING)` | giá trị trùng khớp từng ký tự với DB |
| BOOLEAN | Boolean/boolean | |

UTC đồng bộ ba lớp:
- JVM: `TimeZone.setDefault(TimeZone.getTimeZone("UTC"))` trong `main()` trước `SpringApplication.run`.
- JDBC: `...?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true` (quyết định đã duyệt, CHANGELOG c.2).
- Hibernate: `spring.jpa.properties.hibernate.jdbc.time_zone=UTC`.
- Bean `Clock`: `Clock.systemUTC()`. Mọi "bây giờ" lấy bằng `Instant.now(clock)`.

## 3. Khác biệt cột theo bảng (mã hiện tại → v4)
| Bảng | Thay đổi |
|---|---|
| users | + `avatar_public_id VARCHAR(255) NULL`, + `token_version INT NOT NULL DEFAULT 0`; V5 thêm `email_verified_at` + cho phép `password_hash`/`phone_number` NULL; V8 thêm `warning_count INT NOT NULL DEFAULT 0`, `banned_at DATETIME(3) NULL`, `ban_reason VARCHAR(500) NULL`; V11 thêm `buyer_rating_avg DECIMAL(3,2)`, `buyer_rating_count INT`, `buyer_weighted_score DECIMAL(4,3)`; bảng phụ V8: `user_auction_views`, `user_strikes`; bảng phụ V11: `shops` (1-1 `owner_id`, V14 thêm `deactivated_reason`, `deactivated_at`), `reviews`, `watchlists`; bảng phụ V12: `saved_searches`, `user_email_preferences`; bảng phụ V14: `admin_audit_logs`; bảng phụ V15: `support_conversations` (1-1 `user_id`), `support_chat_messages` (`conversation_id`, `sender_id`, `sender_role`, `content`, `created_at`, `read_at`) |
| categories | `icon_url VARCHAR(500)` → `icon VARCHAR(50)` (tên icon lucide-react); V6 thêm `is_system TINYINT(1) NOT NULL DEFAULT 0` + seed `"Khác"` (`slug = 'khac'`, `is_system = 1`); V7 thêm `parent_id BIGINT NULL` (FK tự tham chiếu `ON DELETE RESTRICT`), `display_order INT NOT NULL DEFAULT 0`, index `(parent_id, display_order)` và seed chuẩn 51 danh mục 2 cấp (9 cha thường + `khac` + 41 con) |
| products | cột `condition` → **`item_condition`** (thuộc tính Java/JSON vẫn là `condition`); enum condition bỏ `USED`; enum status bỏ `REMOVED`; V6 thêm `custom_category_name VARCHAR(100) NULL` |
| product_images | `public_id` → **NOT NULL** |
| auctions | DECIMAL(15,0); bỏ cột `version`; + `active_product_id` cột sinh STORED + `UNIQUE uq_auctions_active_product` (BR-15); + `updated_at`; V8 thêm `ending_soon_notified_at DATETIME(3) NULL`; V9 thêm `leader_ending_soon_email_sent_at DATETIME(3) NULL` + index `idx_auctions_leader_ending_soon (status, leader_ending_soon_email_sent_at, end_time)`; V10 thêm `extension_count INT NOT NULL DEFAULT 0`, `original_end_time DATETIME(3) NULL`; V11 thêm `opening_soon_notified_at DATETIME(3) NULL`, `watch_count INT NOT NULL DEFAULT 0`, index `idx_auctions_opening_soon`; V12 thêm `relisted_from_auction_id BIGINT NULL` (FK tự tham chiếu), `saved_search_notified_at DATETIME(3) NULL`, index `idx_auctions_relisted_from`, `idx_auctions_saved_search_scan` |
| bids | **bỏ** `status`, `invalid_reason`; giữ `UNIQUE (auction_id, amount)`; index `(auction_id, created_at)`; V10 thêm `is_auto TINYINT(1) NOT NULL DEFAULT 0`; bảng phụ V10: `auto_bids (auction_id, user_id, max_amount DECIMAL(15,0), status, created_at, updated_at)` |
| orders | bỏ `delivered_at`, `reminder_24h_sent_at`, `reminder_2h_sent_at`; + `tracking_code VARCHAR(50)`, + `shipped_at`; V8 thêm `winner_email_sent_at DATETIME(3) NULL`; bảng phụ V13: `order_chat_messages (order_id, sender_id, content, created_at, read_at)`; bảng phụ V16 dùng chung Order/Support Chat: `chat_attachments (scope, target_id, order_chat_message_id, support_chat_message_id, uploader_id, public_id, url, original_filename, content_type, file_size_bytes, width, height, created_at)` |
| payments | method chỉ `MOCK_CARD`; status chỉ `SUCCESS`/`FAILED` (bỏ PENDING); bỏ `transaction_ref`, `pending_order_id` |
| notifications | V8+V11+V13+V15 mở rộng `type` ∈ `OUTBID, AUCTION_RESULT, AUCTION_CANCELLED, ORDER_UPDATE, REPORT_RESOLVED, AUCTION_ENDING_SOON, ACCOUNT_WARNING, ACCOUNT_BANNED, WATCHLIST_STARTING_SOON, NEW_REVIEW, SAVED_SEARCH_MATCH, ORDER_CHAT_MESSAGE, SUPPORT_CHAT_MESSAGE`; `ref_type` ∈ AUCTION/ORDER/REPORT/USER/SUPPORT_CONVERSATION |
| reports | bỏ `report_type`, `action`; `order_id` → **`reported_order_id`**; V14 thêm `reported_shop_id` (FK → `shops`), `reported_review_id` (FK → `reviews`), mở rộng CHECK `chk_reports_target` ≥ 1 trong 5 cột đối tượng |

## 4. Cột sinh (generated) trong JPA
`auctions.active_product_id` và `payments.success_order_id` do MySQL tính. Trong entity: **không ánh xạ**, hoặc ánh xạ chỉ đọc
`@Column(name = "...", insertable = false, updatable = false)`. Không bao giờ ghi vào hai cột này.

## 5. Ràng buộc là lớp bảo vệ cuối (Bảng 3.5)
| Quy tắc | Cơ chế | Service xử lý khi vi phạm |
|---|---|---|
| Không trùng mức giá trong phiên | `uq_bids_auction_amount` | bắt `DataIntegrityViolationException` → 409 `CONFLICT` (hoặc BID_TOO_LOW kèm minNextBid mới nếu đọc lại được) |
| Mỗi phiên ≤ 1 đơn | `uq_orders_auction` | 409 `CONFLICT` |
| Mỗi đơn ≤ 1 SUCCESS | `uq_payments_one_success` | 409 `CONFLICT` |
| Idempotency | `uq_payments_idempotency (order_id, idempotency_key)` | trả lại kết quả cũ |
| Mỗi sản phẩm ≤ 1 phiên mở | `uq_auctions_active_product` | Service kiểm tra trước → `PRODUCT_NOT_AVAILABLE`; nếu vẫn đụng UNIQUE → `CONFLICT` |
| Không xóa lịch sử | FK mặc định InnoDB (RESTRICT); CASCADE chỉ ở product_images, notifications | — |

## 6. Flyway
- Phụ thuộc (Spring Boot 4 đã tách module auto-config): `org.springframework.boot:spring-boot-starter-flyway` + `org.flywaydb:flyway-mysql`. Kiểm tra lại tên artifact bằng `.\mvnw.cmd dependency:tree` nếu biên dịch báo thiếu.
- `spring.flyway.enabled=true`, `spring.flyway.locations=classpath:db/migration`.
- Test: Testcontainers MySQL 8.0 + Flyway chạy migration thật (bỏ cách mount `db/design_schema.sql` vào `docker-entrypoint-initdb.d`).
- DB dev cũ (Aiven) đang có schema 14 bảng không có lịch sử Flyway: tạo **database mới** (ví dụ `omnibid_v4`) cho Flyway, không `baseline` trên schema cũ.
- `db/design_schema.sql` và `db/seed_demo.sql` thuộc thế hệ cũ: xóa. Nếu cần dữ liệu demo, viết lại thành `db/demo/seed_demo_v4.sql` (KHÔNG đặt trong `db/migration`), khớp schema v4, chạy tay.
