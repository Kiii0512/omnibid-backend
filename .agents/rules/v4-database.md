---
trigger: glob
globs: "src/main/resources/db/**, **/entity/**, **/repository/**, **/enums/**"
description: "Quy tắc schema, entity, repository theo DB v4."
---
# Database & JPA (v4)
- Schema chỉ do Flyway (`src/main/resources/db/migration/V1__init_schema.sql`, `V2__seed_data.sql`) — bản sao nguyên văn từ `references/sql/`. Không dùng `ddl-auto` khác `none`. Muốn đổi schema: thêm `V3__...sql`, không sửa V1/V2 sau khi đã chạy trên DB dùng chung.
- 10 bảng: users, categories, products, product_images, auctions, bids, orders, payments, notifications, reports.
- Thời gian: `Instant` + cột `DATETIME(3)`; tiền: `BigDecimal` + `@Column(precision = 15, scale = 0)`. Không `LocalDateTime`, không `scale = 2`.
- `@Enumerated(EnumType.STRING)`, giá trị enum khớp ENUM của DB. `products.item_condition` ↔ thuộc tính `condition`.
- Cột sinh `auctions.active_product_id`, `payments.success_order_id`: không ghi (không map hoặc `insertable = false, updatable = false`).
- Repository khóa dòng: dùng `@Query(value = "SELECT * FROM <table> ... FOR UPDATE", nativeQuery = true)` thuần (không kèm `OF <alias>`), không dùng JPQL `@Lock(LockModeType.PESSIMISTIC_WRITE)` + `@QueryHints(jakarta.persistence.lock.timeout = "5000")`. Lý do: Hibernate `7.2.25.Final` (`MySQLDialect`) bật `supportsAliasLocks() = true` và `RowLockStrategy.TABLE` nên sinh `for update of <alias>`, gây lỗi trên TiDB Cloud (`Table '...p1_0' doesn't exist`), trong khi `TiDBDialect` không có sẵn trong `hibernate-core-7.2.25.Final.jar`; `nativeQuery` `FOR UPDATE` thuần tương thích đồng thời TiDB Cloud và MySQL 8. Lock timeout 5s áp dụng ở mức session HikariCP qua `spring.datasource.hikari.connection-init-sql=SET SESSION innodb_lock_wait_timeout = 5` (`application.properties` và `src/test/resources/application.properties`). Chỉ khóa trên `auctions`, `orders`, `products`, `refresh_tokens` (atomic rotation), `auth_action_tokens` (OTP verify/consume) và `reports`; không có truy vấn khóa trên `users`, không `LOCK IN SHARE MODE`.
- Truy vấn quét định kỳ dùng chỉ mục `(status, end_time)`, `(status, start_time)`, `(status, payment_deadline)`, `(status, confirm_deadline)`; trả danh sách id rồi xử lý từng id trong transaction riêng.
- Entity có phương thức chuyển trạng thái theo `BUSINESS_RULES_v4.md` §4; Service không `setStatus(...)` trực tiếp ngoài các phương thức đó.
