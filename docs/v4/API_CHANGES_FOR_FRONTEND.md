# Thay đổi hợp đồng API cho Frontend (backend v4)

Danh sách khởi tạo từ phân tích chênh lệch; agent bổ sung chi tiết (tên trường, ví dụ JSON) trong từng phase.

## Cấu trúc chung
- Lỗi: `{ success:false, error:{ code, message, details } }` thay cho `errorCode`/`message` cấp ngoài; bỏ `timestamp`.
- Thời gian trả dạng `2026-11-20T09:00:00+07:00`; tiền là số nguyên (không `.00`).
- Phân trang `{content,page,size,totalElements,totalPages}`, size mặc định 10, tối đa 100.

## Endpoint đổi
| Cũ | Mới |
|---|---|
| `POST /api/v1/bids` (body có auctionId) | `POST /api/v1/auctions/{id}/bids` body `{amount}` |
| `PATCH /orders/{id}/confirm-receipt` | `POST /orders/{id}/confirm-receipt` |
| `GET /orders/{id}/shipment`, `PATCH /shipments/{id}/status` | `POST /orders/{id}/ship` `{trackingCode?}` |
| `PATCH /notifications/{id}/read` | `POST /notifications/{id}/read` |
| `PATCH /admin/reports/{id}/resolve` (action…) | `POST /admin/reports/{id}/resolve` `{decision, note}` |
| `PATCH /admin/users/{id}` | `POST /admin/users/{id}/ban`, `POST /admin/users/{id}/unban` |
| `PATCH /admin/products/{id}` | `POST /admin/products/{id}/hide` |
| `POST /products` (JSON) | `POST /products` multipart: `product` (JSON) + `files` (1–5) |
| `PATCH /users/me/avatar` | chỉ `POST /users/me/avatar` (phần `file`), trả `{avatarUrl}` |
| STOMP `/ws-auction` (SockJS), `/topic/auction/{id}` | STOMP `/ws` (WebSocket thuần), `/topic/auctions/{id}`, payload `AuctionEvent` |

## Endpoint mới
`POST /auth/logout`, `POST /auth/logout-all`, `POST /auth/google`, `POST /auth/verify-email`, `POST /auth/verify-email/resend`, `POST /auth/forgot-password`, `POST /auth/reset-password`, `POST /users/me/set-password`, `GET /auctions/recommended`, `POST /auctions/{id}/view`, `PUT /auctions/{id}/auto-bid`, `GET /auctions/{id}/auto-bid/me`, `DELETE /auctions/{id}/auto-bid`, `GET /me/strikes`, `GET /admin/users/{id}/strikes`, `POST /admin/users/{id}/strikes`, `POST /admin/users/{id}/strikes/{strikeId}/revoke`, `GET /admin/products/{id}`, `GET /admin/auctions`, `GET /admin/auctions/{id}`, `GET /admin/orders/{id}`, `GET /admin/reports/{id}`.

## Endpoint bị bỏ
`GET /categories/{id}`, `GET /products`, `GET /products/mine/summary`, `PATCH /products/{id}/images/{imageId}/primary`, `GET /bids/mine/summary`,
`GET /orders/summary`, `GET /notifications/unread-count`, `PATCH /notifications/read-all`, `GET /admin/audit-logs`, toàn bộ `/watchlist/**`.

## Hành vi đổi
- Đăng ký (`POST /api/v1/auth/register`): không nhận `address`, bắt buộc mật khẩu ≥8 ký tự gồm chữ hoa + chữ thường + chữ số; trả 201 `UserProfile` (`{ id, fullName, email, phoneNumber, avatarUrl, address, role, status, createdAt, emailVerified, hasPassword }`) và **không cấp token** (gửi OTP xác minh email 6 chữ số sau COMMIT). Email trùng → 400 `VALIDATION_ERROR` kèm `error.details.fields.email`.
- Đăng nhập (`POST /api/v1/auth/login`) & Google Sign-In (`POST /api/v1/auth/google`, body `{ idToken }`): trả 200 `{ accessToken, tokenType: "Bearer", expiresIn, expiresAt: "...+07:00", role, user: { id, fullName, email, role, status, avatarUrl, emailVerified, hasPassword } }`. Mọi tài khoản mới (kể cả tạo từ Google) đều bắt đầu với `emailVerified=false` và nhận mã OTP 6 chữ số `EMAIL_VERIFY` sau COMMIT (đăng nhập lại Google khi chưa xác minh không phát trùng OTP mới). Tài khoản chưa xác minh email (`emailVerified=false`) vẫn đăng nhập/xem/cập nhật hồ sơ bình thường nhưng bị chặn `403 EMAIL_NOT_VERIFIED` khi đặt giá, tạo sản phẩm hoặc tạo phiên đấu giá.
- Xác minh email (`POST /api/v1/auth/verify-email`, `POST /api/v1/auth/verify-email/resend`), Quên/đặt lại mật khẩu (`POST /api/v1/auth/forgot-password`, `POST /api/v1/auth/reset-password`), Đặt mật khẩu cho user Google (`POST /api/v1/users/me/set-password`).
- Đăng xuất thiết bị hiện tại (`POST /api/v1/auth/logout`, Cookie, gọi được kể cả khi access token hết hạn): thu hồi `family_id` của cookie hiện tại, xóa cookie (`Max-Age=0`), không tăng `token_version`, idempotent. Đăng xuất mọi thiết bị (`POST /api/v1/auth/logout-all`, bắt buộc Bearer) và đổi mật khẩu (`PATCH /api/v1/users/me/password`, bổ sung bắt buộc `confirmPassword`, trả `{ message }`): tăng `token_version`, thu hồi toàn bộ refresh token, vô hiệu toàn bộ JWT đã cấp của tài khoản → Frontend xóa token và về trang đăng nhập.
- Hồ sơ (`PATCH /api/v1/users/me`): chỉ nhận `{ fullName, phoneNumber, address }` (bỏ `avatarUrl`). Bỏ `PATCH /api/v1/users/me/avatar` (chỉ giữ `POST /api/v1/users/me/avatar`).
- Đăng nhập sai 5 lần/15 phút theo `(email, IP)` → 429 `TOO_MANY_REQUESTS` kèm header `Retry-After` và `error.details.retryAfterSeconds`.
- JWT của tài khoản `BANNED` luôn nhận 403 `ACCOUNT_BANNED` ở mọi endpoint (kể cả Public); JWT hỏng/hết hạn/`ver` sai bị bỏ qua ở endpoint Public và trả 401 `UNAUTHORIZED` ở endpoint cần đăng nhập.
- WebSocket: đổi endpoint sang `/ws` (WebSocket thuần, bỏ SockJS và `/ws-auction`), kênh `/topic/auctions/{id}`, chỉ đọc (mọi khung `SEND` và `SUBSCRIBE` ngoài `/topic/auctions/{id}` bị từ chối); CORS `allowCredentials=false`.
- **Phiên đấu giá**:
  - `GET /api/v1/auctions`: query `keyword`, `categoryId`, `minPrice`, `maxPrice`, `status`, `endBefore`, `page`, `size` (mặc định 10), `sort` (chỉ nhận `endTime,asc` mặc định, `createdAt,desc`, `currentPrice,asc`, `currentPrice,desc`); loại phiên của sản phẩm `HIDDEN`; trả `Page<AuctionSummary>` (`id, productId, title, primaryImageUrl, categoryId, categoryName, status, startPrice, currentPrice, minNextBid, bidCount, reserveStatus, startTime, endTime, createdAt`).
  - `GET /api/v1/auctions/{id}`: trả `AuctionDetail` (mở rộng `AuctionSummary` thêm `description, condition, images, bidIncrement, seller: { id, fullName }, highestBidderName, viewerIsSeller, viewerIsLeading, reservePrice?, winnerName, finalPrice, closedAt, cancelReason, orderId?`); `reservePrice` chỉ xuất hiện khi `viewerIsSeller=true`, `orderId` chỉ xuất hiện cho người bán/người thắng khi `ENDED`. Phiên của sản phẩm `HIDDEN` → 404 `NOT_FOUND` (trừ ADMIN).
  - `POST /api/v1/auctions` (201): `startTime` bắt buộc lớn hơn thời điểm hiện tại, thời lượng theo cấu hình (`min-duration-minutes`..`max-duration-days`), luôn tạo ở trạng thái `SCHEDULED`, trả `AuctionDetail`.
  - `PATCH /api/v1/auctions/{id}`: chỉ sửa khi `SCHEDULED` (BR-07; `ACTIVE` dù 0 bid → 409 `AUCTION_NOT_EDITABLE`), phát sự kiện WebSocket `AUCTION_UPDATED`, trả `AuctionDetail`.
  - `POST /api/v1/auctions/{id}/cancel`: bắt buộc body `{ reason }` (`@NotBlank`); hủy `ACTIVE` đã có bid → 409 `CANNOT_CANCEL`, trạng thái đã kết thúc/hủy → 409 `INVALID_STATUS_TRANSITION`; trả `AuctionDetail`.
  - `GET /api/v1/auctions/mine`: hỗ trợ `status`, `keyword`, `page`, `size`, `sort`; trả `Page<MyAuctionItem>` (`AuctionSummary` + `reservePrice, orderId`).
- **Đặt giá, Anti-sniping & Auto-Bid (Proxy Bidding — Đợt 3b)**:
  - `POST /api/v1/auctions/{id}/bids` (thay `POST /api/v1/bids`): body `{ amount }`, trả 201 `PlaceBidResponse { bidId, auctionId, amount, submittedAmount, currentPrice, bidCount, minNextBid, leading, wasAutoOutbid, endTime, extensionCount, wasExtended, isAuto }`; `SELF_BID_NOT_ALLOWED` trả 409; `BID_TOO_LOW` kèm `details.minNextBid`. Tự kích hoạt đối đầu với `auto_bids` `ACTIVE` của đối thủ và áp dụng anti-sniping tối đa 1 lần (`window=120s`, `extend=120s`, `maxExtensions=10`); trả rõ `leading` và `wasAutoOutbid` ngay trong response để FE đồng bộ trạng thái chính xác.
  - `PUT /api/v1/auctions/{id}/auto-bid` (mới, `USER`): body `{ maxAmount }`, trả 200 `AutoBidResponse { id, auctionId, maxAmount, status, active, leading, currentPrice, minNextBid, bidCount, endTime, extensionCount, wasExtended, lastAutoBidAmount, lastAutoBidAt, createdAt, updatedAt }`. `maxAmount` tuyệt đối bí mật, không bao giờ lộ cho người dùng khác qua DTO/WS/log.
  - `GET /api/v1/auctions/{id}/auto-bid/me` (mới, `USER`): trả 200 `AutoBidResponse` (kèm `lastAutoBidAmount`, `lastAutoBidAt`) của chính caller hoặc `204 No Content` nếu chưa thiết lập.
  - `DELETE /api/v1/auctions/{id}/auto-bid` (mới, `USER`): chuyển auto-bid của caller sang `CANCELLED` (giữ nguyên mọi bid đã tạo), trả `204 No Content`.
  - `GET /api/v1/auctions/{id}` (`AuctionDetailResponse`): có `viewerIsLeading` (tính từ server, `false` khi chưa đăng nhập, không lộ `highestBidderId`/`maxAmount`), bổ sung `extensionCount`, `originalEndTime`.
  - `GET /api/v1/auctions/{id}/bids`: phân trang `Page<BidHistoryItem>` (`{ id, amount, bidderName, createdAt, isAuto }`, mặc định `createdAt,desc`, whitelist `createdAt`/`amount`).
  - `GET /api/v1/bids/mine`: lọc `auctionId`, trả `Page<MyBidItem>` (`{ id, auctionId, title, primaryImageUrl, amount, createdAt, auctionStatus, currentPrice, endTime, leading, orderId, isAuto }`). Đã xóa `GET /api/v1/bids/mine/summary`.
  - WebSocket `/topic/auctions/{id}`: payload `AuctionEvent { type, auctionId, status, currentPrice, minNextBid, bidCount, highestBidderName, reserveStatus, startTime, endTime, extensionCount, wasExtended, bid?, createdAt }` (`bid` gồm `isAuto`, chỉ xuất hiện ở `BID_PLACED`).
- **Đơn hàng, thanh toán, giao hàng**:
  - `GET /api/v1/orders`: chỉ `USER`, lọc `role` (`BUYER` | `SELLER`, bỏ trống → cả hai) và `status`, phân trang (`size` mặc định 10, `sort` mặc định `createdAt,desc`, whitelist `createdAt`/`finalPrice`/`paymentDeadline`/`confirmDeadline`/`status`), trả `Page<OrderSummary>` (`id, auctionId, productId, title, primaryImageUrl, finalPrice, status, buyer: { id, fullName }, seller: { id, fullName }, paymentDeadline, confirmDeadline, createdAt`). Đã xóa `GET /api/v1/orders/summary`.
  - `GET /api/v1/orders/{id}`: chỉ người mua hoặc người bán (`ADMIN` → 403 `FORBIDDEN`, dùng `/admin/orders/{id}`); trả `OrderDetail` (mở rộng `OrderSummary` thêm `shippingAddress, phoneNumber, trackingCode, paidAt, shippedAt, completedAt, cancelledAt, cancelReason, productStatus, viewerRole`; bỏ `latestPayment`, `allowedActions`, `sellerId`/`buyerId` phẳng).
  - `PATCH /api/v1/orders/{id}/shipping-info`: chỉ người mua, chỉ khi đơn `PENDING_PAYMENT` (trạng thái khác → 409 `INVALID_STATUS_TRANSITION`), trả `OrderDetail`.
  - `POST /api/v1/orders/{id}/payments`: chỉ người mua, bắt buộc header `Idempotency-Key` chuẩn UUID (sai/thiếu → 400 `VALIDATION_ERROR`), body `{ method: "MOCK_CARD", simulateResult? }`; xử lý đồng bộ, luôn trả 200 `{ paymentId, attemptNo, status, orderStatus, failureReason? }` (gửi lặp cùng khóa trả kết quả cũ; không còn `PENDING`/polling; `simulateResult` chỉ có hiệu lực khi `app.payment.simulate-enabled=true`).
  - `GET /api/v1/orders/{id}/payments`: chỉ người mua (`ADMIN` → 403 `FORBIDDEN`), phân trang (`attemptNo,desc` mặc định, whitelist `attemptNo`/`createdAt`/`paidAt`/`amount`/`status`), trả `Page<PaymentHistoryItem>` (`{ id, attemptNo, amount, method, status, failureReason, createdAt, paidAt }`, đổi `paymentId` → `id`).
  - `POST /api/v1/orders/{id}/ship` (mới, thay cho luồng Shipment): chỉ người bán khi đơn `PAID`, body tùy chọn `{ trackingCode? }` (≤ 50 ký tự), trả 200 `{ id, orderStatus, shippedAt, confirmDeadline, trackingCode }`.
  - `POST /api/v1/orders/{id}/confirm-receipt` (đổi từ `PATCH`): chỉ người mua khi đơn `SHIPPING`, trả 200 `{ id, orderStatus, productStatus }` (`HIDDEN` giữ nguyên theo BR-16).
- Danh mục dùng `icon` (tên icon lucide-react) thay `iconUrl`, hỗ trợ cây 2 cấp (`parentId`, `displayOrder`) và bộ chuẩn 51 danh mục (9 cha thường + `Khác` hệ thống + 41 con). Danh mục hệ thống `"Khác"` (`slug = "khac"`, `isSystem = true`, `displayOrder = 999`) luôn nằm cuối danh sách (`ORDER BY is_system ASC, display_order ASC, name ASC`), bị chặn xóa (`409 SYSTEM_CATEGORY_CANNOT_BE_DELETED`), chặn đổi `slug` (`409 SYSTEM_CATEGORY_SLUG_IMMUTABLE`) và chặn gắn cha/con (`409 SYSTEM_CATEGORY_HIERARCHY_NOT_ALLOWED`). Khi tạo/sửa sản phẩm: chặn chọn danh mục cha đang có con (`400 CATEGORY_NOT_LEAF`, bắt buộc chọn danh mục lá hoặc `"Khác"`); nếu chọn `"Khác"` bắt buộc gửi `"customCategoryName"` (2–100 ký tự sau trim; thiếu → `400 CUSTOM_CATEGORY_NAME_REQUIRED`, sai độ dài → `400 INVALID_CUSTOM_CATEGORY_NAME`), còn danh mục thường tự ép về `null`. Trường `"customCategoryName"` (nullable) được trả ra trên toàn bộ DTO sản phẩm và phiên đấu giá; tìm kiếm `keyword` trên `/auctions` khớp cả `title` lẫn `customCategoryName`, và lọc `categoryId` theo danh mục cha tự động bao gồm cả mọi danh mục con.
- **Ảnh đại diện (`POST /api/v1/users/me/avatar`)**: multipart `file` (JPEG/PNG/WEBP kiểm tra bằng magic bytes, ≤ 5 MB), trả 200 `{ avatarUrl }` (không còn trả cả `UserProfile`); tự xóa ảnh cũ trên Cloudinary sau COMMIT.
- **Sản phẩm**:
  - `POST /api/v1/products`: đổi sang `multipart/form-data` với part `product` (JSON: `{ title, description, categoryId, condition }`) và part `files` (1–5 ảnh JPEG/PNG/WEBP ≤ 5 MB); trả 201 `Product`.
  - `GET /api/v1/products/mine`: hỗ trợ `keyword`, `status`, `page`, `size` (mặc định 10), `sort` (`id`, `createdAt`, `updatedAt`, `title`, `status`); trả `Page<ProductListItem>` gồm `id, title, categoryId, categoryName, condition, status, primaryImageUrl, imageCount, activeAuctionId, everAuctioned, createdAt`.
  - `GET /api/v1/products/{id}`: chỉ chủ sở hữu (người khác → 403 `FORBIDDEN`, không tồn tại → 404 `NOT_FOUND`); trả `Product` (mở rộng `ProductListItem` thêm `description, images, updatedAt`, không còn `sellerId`/`sellerName`). `ProductImage` chỉ còn `{ id, imageUrl, isPrimary }` (không lộ `publicId`, `createdAt`).
  - `PATCH /api/v1/products/{id}`: chỉ khi sản phẩm `AVAILABLE` (BR-23), khác → 409 `PRODUCT_NOT_EDITABLE`.
  - `DELETE /api/v1/products/{id}`: trả **200** `data: null` (trước đây 204); từ chối 409 `INVALID_STATUS_TRANSITION` nếu sản phẩm đã từng lên phiên.
  - `POST /api/v1/products/{id}/images`: multipart `files` (nhiều tệp, tổng sau khi thêm ≤ 5, BR-23), trả 201 `Product` (đã gồm ảnh mới).
  - `DELETE /api/v1/products/{id}/images/{imageId}`: trả **200** `Product` (không xóa được ảnh cuối → 400 `INVALID_IMAGE`; nếu xóa ảnh chính sẽ tự chuyển sang ảnh còn lại có `id` nhỏ nhất).
  - Đã xóa: `GET /api/v1/products`, `GET /api/v1/products/mine/summary`, `PATCH /api/v1/products/{id}/images/{imageId}/primary`.
- **Danh mục**:
  - `GET /api/v1/categories`: trả `Page<Category>` (`{ id, name, slug, icon, isSystem, parentId, displayOrder, activeAuctionCount }`), hỗ trợ `keyword`, `page`, `size` (mặc định 10), `sort` (`id`, `name`, `slug`, `createdAt`, `displayOrder`; luôn ghép `isSystem ASC, displayOrder ASC` lên trước). `activeAuctionCount` đếm phiên `ACTIVE` (sản phẩm không `HIDDEN`) và tự cộng dồn các danh mục con lên danh mục cha. Đã xóa `GET /api/v1/categories/{id}`.
  - `GET /api/v1/admin/categories`: trả `Page<AdminCategory>` (`{ id, name, slug, icon, isSystem, productCount, parentId, displayOrder, childCount, activeAuctionCount }`), hỗ trợ `keyword`, phân trang và sắp xếp.
  - `POST /api/v1/admin/categories` (201) và `PUT /api/v1/admin/categories/{id}` (200): nhận `{ name, slug?, icon?, parentId?, displayOrder? }` (`icon` ≤ 50 ký tự `^[a-z0-9-]+$`, `displayOrder` ≥ 0 mặc định `0` khi tạo và giữ nguyên nếu `null` khi sửa), trả `AdminCategory`; slug trùng → 400 `VALIDATION_ERROR` kèm `details.fields.slug`; cấp 3 → 400 `CATEGORY_MAX_DEPTH_EXCEEDED`; tự trỏ mình/hạ cấp cha có con → 400 `CATEGORY_INVALID_PARENT`; gắn cha/con cho `Khác` → 409 `SYSTEM_CATEGORY_HIERARCHY_NOT_ALLOWED`.
  - `DELETE /api/v1/admin/categories/{id}`: trả 200 `data: null`; danh mục hệ thống → 409 `SYSTEM_CATEGORY_CANNOT_BE_DELETED`; còn danh mục con → 409 `CATEGORY_HAS_CHILDREN`; còn sản phẩm → 409 `CATEGORY_IN_USE`.
- **Thông báo (Phase 7 + Đợt 3a)**:
  - `NotificationType` gồm 8 giá trị: `OUTBID`, `AUCTION_RESULT`, `AUCTION_CANCELLED`, `ORDER_UPDATE`, `REPORT_RESOLVED`, `AUCTION_ENDING_SOON`, `ACCOUNT_WARNING`, `ACCOUNT_BANNED`. Tiền trong nội dung định dạng `520.000 ₫`, thời gian theo `+07:00`. Không gửi cho ADMIN.
  - `AuctionScheduler` định kỳ gửi `AUCTION_ENDING_SOON` 1 lần (`auctions.ending_soon_notified_at`) trước `app.auction.ending-soon-minutes` (mặc định 30 phút) cho bidder & viewer 3 ngày gần nhất (loại seller/user khóa), đồng thời gửi email yêu cầu thanh toán cho người thắng phiên sau COMMIT (`orders.winner_email_sent_at`).
- **Đề xuất trang chủ & Tracking (Đợt 3a)**:
  - `POST /api/v1/auctions/{id}/view` (public, trả `204`, `404` nếu phiên không tồn tại): ghi nhận vào `user_auction_views` khi đã đăng nhập (bỏ qua seller), chống spam F5 trong 30 giây.
  - `GET /api/v1/auctions/recommended?limit=8&seed=...` (public, `limit` trong `1..24`): trả `{ mode: "RANDOM" | "PERSONALIZED", items: RecommendedAuctionItem[] }` (toàn bộ field `AuctionSummary` + `reasonCode`, `reasonLabel`, `score`).
- **Cảnh báo & Tự khóa tài khoản (Đợt 3a)**:
  - Đơn quá hạn (`OrderLifecycleSupport.expireOne`) tự ghi nhận strike `UNPAID_ORDER_EXPIRED`; đạt `app.moderation.max-warnings-before-ban` (mặc định 3) tự khóa `BANNED`, lưu `bannedAt`/`banReason`, tăng `token_version`, thu hồi toàn bộ `refresh_tokens` và gửi thông báo + email sau COMMIT.
  - `GET /api/v1/me/strikes`, `GET /api/v1/admin/users/{id}/strikes`, `POST /api/v1/admin/users/{id}/strikes` (`201`, `{ reasonDetail }`), `POST /api/v1/admin/users/{id}/strikes/{strikeId}/revoke` (`200`, `{ revokeReason? }`).
  - `POST /api/v1/admin/users/{id}/unban` hỗ trợ `{ reason?, resetWarnings? }`, tự reset `bannedAt`/`banReason` về `null`.
  - `UserProfileResponse` và `AdminUserResponse` bổ sung `warningCount`, `maxWarningsBeforeBan`, `bannedAt`, `banReason`.
  - `GET /api/v1/notifications`: chỉ `USER`, lọc `isRead`, `type`, phân trang (`size` mặc định 10, `sort` mặc định `createdAt,desc`, whitelist `createdAt`/`id`), trả `Page<Notification>` (`{ id, type, title, content, refType, refId, isRead, createdAt }`, không còn `unreadCount`).
  - `POST /api/v1/notifications/{id}/read` (đổi từ `PATCH`): chỉ người nhận (khác → 403 `FORBIDDEN`; đã đọc → vẫn 200 idempotent), trả `Notification`.
  - Đã xóa `GET /api/v1/notifications/unread-count` và `PATCH /api/v1/notifications/read-all`.
- **Báo cáo vi phạm (Phase 7)**:
  - `POST /api/v1/reports` (201, `USER`): body `{ reportedProductId?, reportedUserId?, reportedOrderId?, reason }` (bắt buộc ≥ 1 đối tượng, `reason` `@NotBlank` ≤ 1000 ký tự; báo cáo đơn chỉ cho bên tham gia → khác 403 `FORBIDDEN`; tự báo cáo bản thân/sản phẩm của mình → 400 `VALIDATION_ERROR`); trả tối giản `{ id, status: "PENDING", createdAt }`. Không còn `reportType`.
  - `GET /api/v1/admin/reports` (`ADMIN`): lọc `status` (không còn mặc định `PENDING`), `targetType` (`PRODUCT`/`USER`/`ORDER`), phân trang (`size` mặc định 10, `sort` mặc định `createdAt,desc`, whitelist `createdAt`/`id`/`status`/`resolvedAt`), trả `Page<AdminReportItem>` (`{ id, reporter: UserRef, targets: ReportTargetSummary, reason, status, createdAt }`).
  - `GET /api/v1/admin/reports/{id}` (mới, `ADMIN`): trả `AdminReportDetail` (mở rộng `AdminReportItem` thêm `adminNote, resolvedBy: UserRef | null, resolvedAt`). `targets` chỉ chứa các trường đối tượng có mặt (`product?`, `user?`, `order?`).
  - `POST /api/v1/admin/reports/{id}/resolve` (đổi từ `PATCH`, `ADMIN`): body `{ decision: "RESOLVED" | "REJECTED", note }` (`note` `@NotBlank`), chỉ đổi trạng thái báo cáo và gửi `REPORT_RESOLVED` sau COMMIT (không khóa user/ẩn sản phẩm/hủy phiên/đổi đơn), trả `AdminReportDetail`.
- **Quản trị (Phase 8)**:
  - `GET /api/v1/admin/users`: lọc `keyword` (tên/email, đổi từ `q`), `status`, `role`, phân trang (`size` mặc định 10, `sort` mặc định `createdAt,desc`, whitelist `createdAt`/`id`/`fullName`/`email`), trả `Page<AdminUser>` (`id, fullName, email, role, status, avatarUrl, phoneNumber, createdAt`).
  - `POST /api/v1/admin/users/{id}/ban` (thay `PATCH /admin/users/{id}`): body tùy chọn `{ reason? }`, không khóa `ADMIN` (409 `CANNOT_BAN_ADMIN`), đã `BANNED` → 409 `INVALID_STATUS_TRANSITION`, giữ nguyên lượt đặt giá (BR-03), trả `{ id, status: "BANNED", cancelledAuctions, cancelledOrders }`.
  - `POST /api/v1/admin/users/{id}/unban` (thay `PATCH /admin/users/{id}`): body tùy chọn `{ reason? }`, chỉ khi `BANNED` → `ACTIVE`, không khôi phục phiên/đơn đã hủy, trả `{ id, status: "ACTIVE" }`.
  - `GET /api/v1/admin/products`: lọc `keyword`, `categoryId`, `status`, phân trang (`createdAt,desc`, whitelist `createdAt`/`id`/`title`), trả `Page<AdminProductItem>` (`ProductListItem` + `seller: UserRef`).
  - `GET /api/v1/admin/products/{id}` (mới): trả `AdminProductDetail` (`Product` + `seller: UserSummary`, bao gồm cả sản phẩm `HIDDEN`).
  - `POST /api/v1/admin/products/{id}/hide` (thay `PATCH /admin/products/{id}`): body tùy chọn `{ reason? }`, `HIDDEN` là trạng thái cuối không có API bỏ ẩn (đã `HIDDEN`/`SOLD` → 409 `INVALID_STATUS_TRANSITION`), trả `{ id, status: "HIDDEN", cancelledAuctions, cancelledOrders }`.
  - `GET /api/v1/admin/auctions` (mới): lọc `keyword`, `status`, `sellerId`, phân trang (`createdAt,desc`, whitelist `createdAt`/`id`/`startTime`/`endTime`/`currentPrice`), trả `Page<AdminAuctionItem>` (`AuctionSummary` + `seller: UserRef, reservePrice`).
  - `GET /api/v1/admin/auctions/{id}` (mới) và `POST /api/v1/admin/auctions/{id}/cancel` (body `{ reason }` bắt buộc): trả `AdminAuctionDetail` (gồm `reservePrice`, `seller`/`highestBidder`/`winner` dạng `UserSummary`, `productStatus`, `orderId`).
  - `GET /api/v1/admin/orders`: lọc `status`, `buyerId`, `sellerId`, `fromDate`, `toDate` (đổi từ `from`/`to`, lọc theo `created_at`), phân trang (`createdAt,desc`, whitelist `createdAt`/`id`/`finalPrice`/`paymentDeadline`), trả `Page<OrderSummary>`.
  - `GET /api/v1/admin/orders/{id}` (mới) và `POST /api/v1/admin/orders/{id}/cancel` (body `{ reason }` bắt buộc, chỉ cho `PENDING_PAYMENT`, các trạng thái khác → 409 `INVALID_STATUS_TRANSITION`): trả `AdminOrderDetail` (gồm `buyer`/`seller` dạng `UserSummary`, `productStatus`, `payments: PaymentHistoryItem[]`).
  - `GET /api/v1/admin/statistics`: bỏ tham số `from`/`to`, trả số liệu tích lũy `{ totalUsers, bannedUsers, auctionsByStatus, ordersByStatus, completedOrderValue, pendingReports }` đủ mọi khóa trạng thái kể cả 0.
  - Đã xóa `GET /api/v1/admin/audit-logs`, `PATCH /api/v1/admin/users/{id}`, `PATCH /api/v1/admin/products/{id}`.
