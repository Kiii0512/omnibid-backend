# OmniBid — Online Auction System (Backend)

[![Backend CI](https://github.com/Kiii0512/omnibid-backend/actions/workflows/ci.yml/badge.svg)](https://github.com/Kiii0512/omnibid-backend/actions/workflows/ci.yml)

Hệ thống Backend cho nền tảng đấu giá trực tuyến **OmniBid**, xây dựng theo kiến trúc phân tầng nguyên khối (**Monolith Layered Architecture**) trên **Spring Boot 4.0.9**, **Java 21 LTS**, **MySQL 8.0+**, **Flyway**, **Cloudinary**, **Springdoc OpenAPI (Swagger UI)** và **WebSocket STOMP**.

---

## 1. Yêu cầu môi trường

- **Java 21 LTS** (OpenJDK / Eclipse Temurin 21)
- **MySQL 8.0+** (charset `utf8mb4`, collation `utf8mb4_unicode_ci`) — hoặc dùng **Docker Compose**
- **Docker & Docker Compose** (cho triển khai container và chạy Integration Tests bằng Testcontainers)

---

## 2. Cấu hình `.env` và `ADMIN_INITIAL_PASSWORD`

Tất cả bí mật và thông số môi trường được nạp từ biến môi trường hoặc tệp `.env` (không commit `.env` lên Git):

```bash
cp .env.example .env
```

Các biến quan trọng:

| Biến môi trường | Mô tả |
| :--- | :--- |
| `MYSQL_DATABASE`, `MYSQL_USER`, `MYSQL_PASSWORD`, `MYSQL_ROOT_PASSWORD` | Cấu hình MySQL cho Docker Compose |
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | Kết nối MySQL cho chạy local (`docker-compose.yml` tự trỏ `DB_URL` về service `mysql`) |
| `JWT_SECRET` | Khóa bí mật ký HS256 (tối thiểu 32 ký tự / 256-bit) |
| `JWT_ACCESS_EXPIRATION_MS` | Thời hạn Access Token tính theo ms (mặc định `900000` = 15 phút) |
| `REFRESH_TOKEN_EXPIRATION_DAYS` | Thời hạn Refresh Token theo ngày (mặc định `7`) |
| `REFRESH_COOKIE_NAME` | Tên HttpOnly cookie (mặc định `omnibid_refresh_token`) |
| `COOKIE_SECURE`, `COOKIE_SAME_SITE`, `COOKIE_PATH` | Thuộc tính cookie (`COOKIE_SECURE=true` trên HTTPS production, `Path=/api/v1/auth`) |
| `CORS_ALLOWED_ORIGINS` | Danh sách origin hợp lệ phân cách bằng dấu phẩy (cấm `*` khi bật credentials) |
| `ADMIN_INITIAL_EMAIL`, `ADMIN_INITIAL_PASSWORD` | Tài khoản ADMIN khởi tạo lần đầu |
| `CLOUDINARY_CLOUD_NAME`, `CLOUDINARY_API_KEY`, `CLOUDINARY_API_SECRET` | Cấu hình Cloudinary (tùy chọn khi khởi động; cần khi upload ảnh) |

### Cách hoạt động của `ADMIN_INITIAL_PASSWORD`

- Flyway (`V2__seed_data.sql`) **không** chứa mật khẩu ADMIN hardcode, chỉ seed danh mục sản phẩm.
- `AdminBootstrapInitializer` chạy sau khi Flyway hoàn tất:
  - Nếu tài khoản `ADMIN_INITIAL_EMAIL` (mặc định `admin@omnibid.local`) **chưa tồn tại**: tạo mới với mật khẩu từ `ADMIN_INITIAL_PASSWORD` đã hash bằng `BCryptPasswordEncoder`.
  - Nếu **đã tồn tại**: bỏ qua (idempotent, không ghi đè mật khẩu).
  - Nếu **chưa tồn tại** nhưng `ADMIN_INITIAL_PASSWORD` bị trống hoặc còn giá trị mẫu `CHANGE_ME_TO_A_STRONG_PASSWORD`: ứng dụng **fail-fast** khi khởi động.

---

## 3. Chạy Backend Local

```powershell
# PowerShell (Windows)
Copy-Item .env.example .env
# Sửa .env (DB_*, JWT_SECRET, ADMIN_INITIAL_PASSWORD)
.\mvnw.cmd spring-boot:run -Dspring-boot.run.profiles=dev
```

Chạy chế độ Demo (nạp dữ liệu mẫu `V4__demo_data.sql`, rút ngắn thời lượng phiên xuống 2 phút):

```powershell
.\mvnw.cmd spring-boot:run -Dspring-boot.run.profiles=demo
```

Ứng dụng lắng nghe tại `http://localhost:8080`.

---

## 4. Chạy bằng Docker Compose

```bash
cp .env.example .env
# Cập nhật các biến CHANGE_ME_* trong .env
docker compose up --build -d
docker compose logs -f backend
docker compose down
```

- MySQL sử dụng named volume `mysql_data`; `docker compose down` **không** xóa dữ liệu database (chỉ xóa khi dùng `docker compose down -v`).
- Backend chỉ khởi động sau khi MySQL pass healthcheck (`mysqladmin ping`).
- Health endpoint: `GET http://localhost:8080/actuator/health`.

---

## 5. Swagger UI & OpenAPI

- **Swagger UI:** `http://localhost:8080/swagger-ui/index.html`
- **OpenAPI JSON:** `http://localhost:8080/v3/api-docs`
- Hỗ trợ xác thực `Bearer JWT` trực tiếp qua nút **Authorize** trên Swagger UI.

---

## 6. Authentication Flow (Access Token + Refresh Token HttpOnly Cookie)

Hệ thống không lưu JWT hoặc refresh token trong `localStorage`:

1. `POST /api/v1/auth/login`
   - Trả `accessToken` ngắn hạn (mặc định 15 phút) trong JSON body (giữ trong bộ nhớ RAM của client).
   - Đặt `refreshToken` (opaque 256-bit, chỉ lưu SHA-256 hash trong bảng `refresh_tokens`) vào **HttpOnly Cookie** (`Path=/api/v1/auth`, `SameSite=Lax`, `Secure` bật ở HTTPS production). Không trả `refreshToken` trong body.
2. Client gọi API bảo vệ với `Authorization: Bearer <accessToken>`.
3. Khi `accessToken` hết hạn (401), client gọi `POST /api/v1/auth/refresh` với `credentials: 'include'`.
   - Backend kiểm tra `Origin`/`Referer` chống CSRF, khóa dòng `PESSIMISTIC_WRITE`, kiểm tra hạn & trạng thái tài khoản, **rotate** sang refresh token mới trong cùng `family_id`, thu hồi token cũ và cấp `accessToken` mới.
   - Nếu phát hiện tái sử dụng token đã thu hồi (**reuse detection**): thu hồi toàn bộ `family_id`, xóa cookie và trả `401 UNAUTHORIZED`.
4. `POST /api/v1/auth/logout` (đăng xuất thiết bị hiện tại): đọc cookie refresh token, thu hồi toàn bộ chuỗi `family_id` của thiết bị hiện tại (không tăng `token_version`, không ảnh hưởng thiết bị khác) và xóa cookie (`Max-Age=0`), hoạt động idempotent kể cả khi access token đã hết hạn.
5. `POST /api/v1/auth/logout-all` (hoặc đổi mật khẩu / bị khóa tài khoản): yêu cầu đã xác thực, tăng `token_version`, thu hồi toàn bộ refresh token của tài khoản trên mọi thiết bị và xóa cookie (`Max-Age=0`).

Xem chi tiết tích hợp Frontend (single-flight refresh interceptor, xử lý CSRF, logout) tại [docs/AUTH_AND_WEBSOCKET.md](docs/AUTH_AND_WEBSOCKET.md).

---

## 7. WebSocket & STOMP Realtime Notifications

- **Endpoint:** `ws://localhost:8080/ws` (STOMP thuần qua WebSocket, không SockJS)
- **Prefixes:** Broker `/topic`, `/queue` · App `/app` · User `/user`
- **Destinations:**
  - `/user/queue/notifications` — Thông báo cá nhân realtime (bắt buộc JWT hợp lệ trên STOMP `CONNECT` header `Authorization: Bearer <accessToken>`). Không thể giả mạo user ID để subscribe thông báo của người khác.
  - `/topic/auctions/{id}` — Sự kiện phiên đấu giá (`BID_PLACED`, `AUCTION_UPDATED`, `AUCTION_ENDED`, `AUCTION_CANCELLED`).
- **Bảo đảm giao dịch:** Thông báo chỉ được lưu DB trong `REQUIRES_NEW` sau `AFTER_COMMIT` của transaction nghiệp vụ, rồi mới đẩy qua `SimpMessagingTemplate.convertAndSendToUser(username, "/queue/notifications", payload)`. Nếu user offline, thông báo vẫn được lưu đầy đủ trong DB và đọc qua `GET /api/v1/notifications`.

Xem hướng dẫn tích hợp STOMP client và payload chi tiết tại [docs/AUTH_AND_WEBSOCKET.md](docs/AUTH_AND_WEBSOCKET.md).

---

## 8. Lệnh Build, Test và Verify

```bash
# Biên dịch mã nguồn & test (Java 21)
./mvnw test-compile

# Chạy toàn bộ Unit Tests (không cần Docker)
./mvnw test

# Chạy toàn bộ Unit Tests kèm báo cáo JaCoCo (target/site/jacoco/index.html)
./mvnw test -Pcoverage

# Chạy toàn bộ Unit Tests + Integration Tests (Testcontainers MySQL 8.0, cần Docker)
./mvnw clean verify

# Đóng gói JAR
./mvnw clean package -DskipTests
```

GitHub Actions CI/CD (`.github/workflows/ci.yml`) tự động chạy `./mvnw --batch-mode --no-transfer-progress verify -Pcoverage` trên `ubuntu-latest` với JDK 21 (Temurin) khi push hoặc tạo pull request và lưu artifact `jacoco-report` (`target/site/jacoco`). Khi push vào `main`, job `build-and-push` sẽ build và push Docker image lên Docker Hub (cần cấu hình GitHub Secrets `DOCKERHUB_USERNAME` và `DOCKERHUB_TOKEN`).
