package com.omnibid.common;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

@Getter
@RequiredArgsConstructor
public enum ErrorCode {

    // 400 Bad Request
    VALIDATION_ERROR(HttpStatus.BAD_REQUEST, "Dữ liệu đầu vào không hợp lệ"),
    INVALID_IMAGE(HttpStatus.BAD_REQUEST, "Tệp ảnh không hợp lệ"),
    INVALID_OR_EXPIRED_OTP(HttpStatus.BAD_REQUEST, "Mã xác nhận không đúng hoặc đã hết hạn"),
    CUSTOM_CATEGORY_NAME_REQUIRED(HttpStatus.BAD_REQUEST, "Vui lòng nhập tên loại sản phẩm cụ thể khi chọn danh mục Khác"),
    INVALID_CUSTOM_CATEGORY_NAME(HttpStatus.BAD_REQUEST, "Tên loại sản phẩm cụ thể phải từ 2 đến 100 ký tự"),
    CATEGORY_MAX_DEPTH_EXCEEDED(HttpStatus.BAD_REQUEST, "Chỉ hỗ trợ danh mục tối đa 2 cấp (danh mục cha và danh mục con)"),
    CATEGORY_INVALID_PARENT(HttpStatus.BAD_REQUEST, "Danh mục cha không hợp lệ"),
    CATEGORY_NOT_LEAF(HttpStatus.BAD_REQUEST, "Vui lòng chọn danh mục con cụ thể hoặc danh mục Khác"),
    SELF_WATCH_NOT_ALLOWED(HttpStatus.BAD_REQUEST, "Không thể tự theo dõi phiên đấu giá của chính mình"),
    CHAT_ATTACHMENT_UNSUPPORTED_TYPE(HttpStatus.BAD_REQUEST, "Chỉ hỗ trợ tệp ảnh hợp lệ (JPG, PNG, WEBP, GIF)"),
    CHAT_ATTACHMENT_INVALID_STATE(HttpStatus.BAD_REQUEST, "Tệp đính kèm không tồn tại hoặc không hợp lệ cho cuộc trò chuyện này"),

    // 401 Unauthorized
    UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "Chưa xác thực hoặc phiên đăng nhập không hợp lệ"),

    // 403 Forbidden
    FORBIDDEN(HttpStatus.FORBIDDEN, "Bạn không có quyền thực hiện hành động này"),
    ACCOUNT_BANNED(HttpStatus.FORBIDDEN, "Tài khoản đã bị khóa"),
    EMAIL_NOT_VERIFIED(HttpStatus.FORBIDDEN, "Vui lòng xác minh email trước khi thực hiện thao tác này"),
    ORDER_CHAT_ADMIN_READ_ONLY(HttpStatus.FORBIDDEN, "Quản trị viên chỉ có quyền xem lịch sử trò chuyện của đơn hàng"),

    // 404 Not Found
    NOT_FOUND(HttpStatus.NOT_FOUND, "Không tìm thấy tài nguyên"),

    // 409 Conflict
    AUCTION_NOT_ACTIVE(HttpStatus.CONFLICT, "Phiên đấu giá không đang diễn ra"),
    BID_TOO_LOW(HttpStatus.CONFLICT, "Mức giá đặt thấp hơn mức tối thiểu"),
    ALREADY_LEADING(HttpStatus.CONFLICT, "Bạn đang là người dẫn đầu phiên đấu giá này"),
    SELF_BID_NOT_ALLOWED(HttpStatus.CONFLICT, "Không thể tự đặt giá trên phiên của chính mình"),
    AUCTION_NOT_EDITABLE(HttpStatus.CONFLICT, "Phiên đấu giá không thể chỉnh sửa ở trạng thái hiện tại"),
    CANNOT_CANCEL(HttpStatus.CONFLICT, "Không thể hủy phiên đấu giá này"),
    PRODUCT_NOT_AVAILABLE(HttpStatus.CONFLICT, "Sản phẩm không khả dụng để tạo phiên đấu giá"),
    PRODUCT_NOT_EDITABLE(HttpStatus.CONFLICT, "Sản phẩm không thể chỉnh sửa ở trạng thái hiện tại"),
    INVALID_STATUS_TRANSITION(HttpStatus.CONFLICT, "Chuyển trạng thái không hợp lệ"),
    CANNOT_BAN_ADMIN(HttpStatus.CONFLICT, "Không thể khóa tài khoản quản trị viên"),
    CANNOT_STRIKE_ADMIN(HttpStatus.CONFLICT, "Không thể ghi nhận cảnh báo cho tài khoản quản trị viên"),
    STRIKE_ALREADY_REVOKED(HttpStatus.CONFLICT, "Cảnh báo này đã được thu hồi trước đó"),
    SHOP_SLUG_ALREADY_EXISTS(HttpStatus.CONFLICT, "Đường dẫn (slug) cửa hàng đã được sử dụng"),
    REVIEW_ORDER_NOT_COMPLETED(HttpStatus.CONFLICT, "Chỉ có thể đánh giá sau khi đơn hàng đã hoàn tất"),
    REVIEW_ALREADY_EXISTS(HttpStatus.CONFLICT, "Bạn đã đánh giá đơn hàng này rồi"),
    REVIEW_EDIT_LIMIT_EXCEEDED(HttpStatus.CONFLICT, "Đánh giá chỉ được phép chỉnh sửa tối đa 1 lần"),
    REVIEW_EDIT_WINDOW_EXPIRED(HttpStatus.CONFLICT, "Đã quá thời hạn chỉnh sửa đánh giá"),
    REVIEW_HIDDEN_NOT_EDITABLE(HttpStatus.CONFLICT, "Không thể chỉnh sửa đánh giá đã bị ẩn"),
    AUCTION_NOT_WATCHABLE(HttpStatus.CONFLICT, "Chỉ có thể theo dõi phiên đấu giá đang diễn ra hoặc sắp diễn ra"),
    AUCTION_NOT_RELISTABLE(HttpStatus.CONFLICT, "Không thể đăng lại phiên đấu giá này ở trạng thái hiện tại"),
    SAVED_SEARCH_LIMIT_EXCEEDED(HttpStatus.CONFLICT, "Bạn đã đạt giới hạn tối đa số bộ lọc tìm kiếm đã lưu"),
    ORDER_CHAT_CLOSED(HttpStatus.CONFLICT, "Phòng trò chuyện của đơn hàng này đã đóng và chỉ cho phép xem lại lịch sử"),
    SHOP_ALREADY_INACTIVE(HttpStatus.CONFLICT, "Gian hàng này đã bị vô hiệu hóa trước đó"),
    SHOP_ALREADY_ACTIVE(HttpStatus.CONFLICT, "Gian hàng này đang ở trạng thái hoạt động"),
    REVIEW_ALREADY_HIDDEN(HttpStatus.CONFLICT, "Đánh giá này đã bị ẩn trước đó"),
    REVIEW_NOT_HIDDEN(HttpStatus.CONFLICT, "Đánh giá này hiện không bị ẩn"),
    CATEGORY_IN_USE(HttpStatus.CONFLICT, "Danh mục đang có sản phẩm, không thể xóa"),
    CATEGORY_HAS_CHILDREN(HttpStatus.CONFLICT, "Không thể xóa danh mục đang có danh mục con"),
    SYSTEM_CATEGORY_CANNOT_BE_DELETED(HttpStatus.CONFLICT, "Không thể xóa danh mục hệ thống Khác"),
    SYSTEM_CATEGORY_SLUG_IMMUTABLE(HttpStatus.CONFLICT, "Không thể thay đổi slug của danh mục hệ thống Khác"),
    SYSTEM_CATEGORY_HIERARCHY_NOT_ALLOWED(HttpStatus.CONFLICT, "Không thể gắn danh mục cha hoặc danh mục con cho danh mục hệ thống Khác"),
    ORDER_EXPIRED(HttpStatus.CONFLICT, "Đơn hàng đã quá hạn thanh toán"),
    ORDER_CANCELLED(HttpStatus.CONFLICT, "Đơn hàng đã bị hủy"),
    OAUTH_EMAIL_CONFLICT_UNVERIFIED(HttpStatus.CONFLICT, "Email này đã được đăng ký nhưng chưa xác minh. Vui lòng đăng nhập bằng mật khẩu hoặc đặt lại mật khẩu qua OTP email trước."),
    PASSWORD_ALREADY_SET(HttpStatus.CONFLICT, "Tài khoản đã có mật khẩu, vui lòng sử dụng chức năng đổi mật khẩu"),
    CONFLICT(HttpStatus.CONFLICT, "Xung đột dữ liệu, vui lòng thử lại"),

    // 413 Payload Too Large
    PAYLOAD_TOO_LARGE(HttpStatus.PAYLOAD_TOO_LARGE, "Dung lượng yêu cầu vượt quá giới hạn cho phép (25MB)"),
    CHAT_ATTACHMENT_TOO_LARGE(HttpStatus.PAYLOAD_TOO_LARGE, "Kích thước ảnh vượt quá giới hạn cho phép (10MB)"),

    // 429 Too Many Requests
    TOO_MANY_REQUESTS(HttpStatus.TOO_MANY_REQUESTS, "Quá nhiều yêu cầu, vui lòng thử lại sau"),

    // 500 Internal Server Error
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "Đã xảy ra lỗi hệ thống"),

    // 502 Bad Gateway
    IMAGE_UPLOAD_FAILED(HttpStatus.BAD_GATEWAY, "Không thể tải ảnh lên dịch vụ lưu trữ"),

    // 503 Service Unavailable
    SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "Dịch vụ tạm thời chưa được cấu hình");

    private final HttpStatus status;
    private final String defaultMessage;
}
