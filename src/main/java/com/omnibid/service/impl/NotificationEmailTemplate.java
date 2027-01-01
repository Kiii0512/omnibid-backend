package com.omnibid.service.impl;

import com.omnibid.common.NotificationTemplates;
import com.omnibid.config.DateTimeConfig;
import com.omnibid.service.EmailService;
import org.springframework.util.StringUtils;
import org.springframework.web.util.HtmlUtils;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeFormatter;

final class NotificationEmailTemplate {

    private static final String SYSTEM_FONT =
            "-apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, Arial, sans-serif";
    private static final DateTimeFormatter DEADLINE_FORMATTER =
            DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(DateTimeConfig.DISPLAY_ZONE);
    private static final DateTimeFormatter END_TIME_SECONDS_FORMATTER =
            DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss").withZone(DateTimeConfig.DISPLAY_ZONE);

    record RenderedEmail(String subject, String plainText, String html) {}

    private NotificationEmailTemplate() {}

    static RenderedEmail renderWinnerPayment(EmailService.WinnerPaymentEmailPayload payload) {
        String name = safeName(payload.recipientName());
        String productTitle = StringUtils.hasText(payload.productTitle())
                ? payload.productTitle().trim()
                : "Sản phẩm đấu giá";
        String formattedPrice = NotificationTemplates.formatCurrency(payload.finalPrice());
        String deadlineText = formatDeadline(payload.paymentDeadline());
        String paymentUrl = StringUtils.hasText(payload.paymentUrl()) ? payload.paymentUrl().trim() : "";
        int maxWarnings = Math.max(1, payload.maxWarningsBeforeBan());

        String subject = "[OmniBid] Chúc mừng bạn thắng đấu giá - Vui lòng thanh toán trước hạn";
        String preheader = "Đơn #" + payload.orderId() + " (" + productTitle + ") cần thanh toán trước " + deadlineText + ".";
        String heading = "Chúc mừng bạn đã thắng phiên đấu giá!";
        String warningPolicy = "Lưu ý: Đơn hàng quá hạn không thanh toán sẽ bị ghi nhận 1 cảnh báo. "
                + "Tài khoản sẽ tự động bị khóa khi đạt " + maxWarnings + "/" + maxWarnings + " cảnh báo.";

        String plainText = "OmniBid — " + heading + "\n\n"
                + "Xin chào " + name + ",\n\n"
                + "Chúc mừng bạn đã chiến thắng phiên đấu giá cho sản phẩm: " + productTitle + "\n"
                + "- Mã đơn hàng: #" + payload.orderId() + "\n"
                + "- Giá thắng: " + formattedPrice + "\n"
                + "- Hạn thanh toán (GMT+7): " + deadlineText + "\n"
                + (paymentUrl.isEmpty() ? "" : "- Thanh toán tại: " + paymentUrl + "\n")
                + "\n" + warningPolicy + "\n\n"
                + "---\n"
                + "Email này được gửi tự động từ hệ thống OmniBid, vui lòng không trả lời trực tiếp.\n"
                + "© 2026 OmniBid. Nền tảng đấu giá trực tuyến.\n";

        String bodyContent = "<p style=\"margin:0 0 16px 0;font-size:15px;line-height:24px;color:#334155;\">"
                + "Chúc mừng bạn đã chiến thắng phiên đấu giá. Vui lòng hoàn tất thanh toán trước hạn để người bán tiến hành giao hàng:"
                + "</p>"
                + "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" style=\"background-color:#F8FAFC;border:1px solid #E2E8F0;border-radius:10px;margin:0 0 20px 0;\">"
                + "<tr><td style=\"padding:16px 20px;\">"
                + infoRow("Sản phẩm", escapeHtml(productTitle))
                + infoRow("Mã đơn hàng", "#" + payload.orderId())
                + infoRow("Giá thắng", "<strong style=\"color:#1D4ED8;\">" + escapeHtml(formattedPrice) + "</strong>")
                + infoRow("Hạn thanh toán (GMT+7)", "<strong style=\"color:#B91C1C;\">" + escapeHtml(deadlineText) + "</strong>")
                + "</td></tr></table>"
                + (paymentUrl.isEmpty() ? "" :
                "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" style=\"margin:0 0 20px 0;\">"
                        + "<tr><td align=\"center\">"
                        + "<a href=\"" + escapeHtml(paymentUrl) + "\" style=\"display:inline-block;background-color:#1D4ED8;color:#FFFFFF;text-decoration:none;font-size:15px;font-weight:700;padding:12px 24px;border-radius:8px;\">Thanh toán đơn hàng ngay</a>"
                        + "</td></tr></table>")
                + noticeBox("#F59E0B", "Chính sách thanh toán", escapeHtml(warningPolicy));

        String html = wrapHtml(escapeHtml(preheader), escapeHtml(heading), escapeHtml(name), bodyContent, "#1D4ED8");
        return new RenderedEmail(subject, plainText, html);
    }

    static RenderedEmail renderAccountWarning(EmailService.AccountModerationEmailPayload payload) {
        String name = safeName(payload.recipientName());
        int count = payload.warningCount();
        int max = Math.max(1, payload.maxWarningsBeforeBan());
        String detail = StringUtils.hasText(payload.reasonDetail())
                ? payload.reasonDetail().trim()
                : "Không thanh toán hoặc hủy đơn hàng đấu giá";

        String subject = "[OmniBid] Cảnh báo tài khoản (" + count + "/" + max + ")";
        String preheader = "Tài khoản OmniBid của bạn vừa nhận cảnh báo " + count + "/" + max + ".";
        String heading = "Thông báo cảnh báo tài khoản (" + count + "/" + max + ")";
        String policyNote = "Nếu tài khoản đạt " + max + "/" + max
                + " cảnh báo, hệ thống sẽ tự động khóa tài khoản và thu hồi mọi phiên đăng nhập.";

        String plainText = "OmniBid — " + heading + "\n\n"
                + "Xin chào " + name + ",\n\n"
                + "Tài khoản OmniBid của bạn vừa nhận một cảnh báo vi phạm.\n"
                + "- Mức cảnh báo hiện tại: " + count + "/" + max + "\n"
                + "- Lý do: " + detail + "\n\n"
                + policyNote + "\n\n"
                + "---\n"
                + "Email này được gửi tự động từ hệ thống OmniBid, vui lòng không trả lời trực tiếp.\n"
                + "© 2026 OmniBid. Nền tảng đấu giá trực tuyến.\n";

        String bodyContent = "<p style=\"margin:0 0 16px 0;font-size:15px;line-height:24px;color:#334155;\">"
                + "Tài khoản của bạn vừa ghi nhận một cảnh báo vi phạm quy định giao dịch trên OmniBid:"
                + "</p>"
                + "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" style=\"background-color:#FFFBEB;border:1px solid #FDE68A;border-radius:10px;margin:0 0 20px 0;\">"
                + "<tr><td style=\"padding:16px 20px;\">"
                + infoRow("Số cảnh báo hiện tại", "<strong style=\"color:#B45309;\">" + count + "/" + max + "</strong>")
                + infoRow("Chi tiết", escapeHtml(detail))
                + "</td></tr></table>"
                + noticeBox("#F59E0B", "Lưu ý quan trọng", escapeHtml(policyNote));

        String html = wrapHtml(escapeHtml(preheader), escapeHtml(heading), escapeHtml(name), bodyContent, "#F59E0B");
        return new RenderedEmail(subject, plainText, html);
    }

    static RenderedEmail renderAccountBanned(EmailService.AccountModerationEmailPayload payload) {
        String name = safeName(payload.recipientName());
        String banReason = StringUtils.hasText(payload.banReason())
                ? payload.banReason().trim()
                : "Vi phạm quy định giao dịch nhiều lần";

        String subject = "[OmniBid] Thông báo khóa tài khoản";
        String preheader = "Tài khoản OmniBid của bạn đã bị khóa do vi phạm quy định.";
        String heading = "Tài khoản của bạn đã bị khóa";
        String note = "Mọi phiên đăng nhập đang hoạt động đã được thu hồi. Nếu bạn cho rằng đây là nhầm lẫn, vui lòng liên hệ quản trị viên OmniBid để được hỗ trợ xem xét.";

        String plainText = "OmniBid — " + heading + "\n\n"
                + "Xin chào " + name + ",\n\n"
                + "Tài khoản OmniBid của bạn đã bị khóa.\n"
                + "- Lý do: " + banReason + "\n\n"
                + note + "\n\n"
                + "---\n"
                + "Email này được gửi tự động từ hệ thống OmniBid, vui lòng không trả lời trực tiếp.\n"
                + "© 2026 OmniBid. Nền tảng đấu giá trực tuyến.\n";

        String bodyContent = "<p style=\"margin:0 0 16px 0;font-size:15px;line-height:24px;color:#334155;\">"
                + "Tài khoản OmniBid của bạn đã bị tạm khóa quyền truy cập."
                + "</p>"
                + "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" style=\"background-color:#FEF2F2;border:1px solid #FECACA;border-radius:10px;margin:0 0 20px 0;\">"
                + "<tr><td style=\"padding:16px 20px;\">"
                + infoRow("Lý do khóa", "<strong style=\"color:#B91C1C;\">" + escapeHtml(banReason) + "</strong>")
                + "</td></tr></table>"
                + noticeBox("#DC2626", "Hỗ trợ tài khoản", escapeHtml(note));

        String html = wrapHtml(escapeHtml(preheader), escapeHtml(heading), escapeHtml(name), bodyContent, "#DC2626");
        return new RenderedEmail(subject, plainText, html);
    }

    static RenderedEmail renderLeaderEndingSoon(EmailService.LeaderEndingSoonEmailPayload payload) {
        String name = safeName(payload.recipientName());
        String productTitle = StringUtils.hasText(payload.productTitle())
                ? payload.productTitle().trim()
                : "Sản phẩm đấu giá";
        String formattedPrice = NotificationTemplates.formatCurrency(payload.leadingPrice());
        String remainingText = StringUtils.hasText(payload.remainingLabel())
                ? payload.remainingLabel().trim()
                : "sắp hết giờ";
        String endTimeText = payload.endTime() != null ? END_TIME_SECONDS_FORMATTER.format(payload.endTime()) : "";
        String auctionUrl = StringUtils.hasText(payload.auctionUrl()) ? payload.auctionUrl().trim() : "";

        String subject = "[OmniBid] Phiên đấu giá bạn đang dẫn đầu sắp kết thúc";
        String preheader = "Phiên \"" + productTitle + "\" còn " + remainingText + " (kết thúc lúc " + endTimeText + ").";
        String heading = "Phiên đấu giá bạn đang dẫn đầu sắp kết thúc";
        String outbidNote = "Lưu ý: Người tham gia khác vẫn có thể đặt mức giá cao hơn trước khi phiên chính thức đóng. "
                + "Hãy theo dõi phiên để không bỏ lỡ món hàng bạn mong muốn.";

        String plainText = "OmniBid — " + heading + "\n\n"
                + "Xin chào " + name + ",\n\n"
                + "Phiên đấu giá bạn đang dẫn đầu sắp kết thúc:\n"
                + "- Sản phẩm: " + productTitle + "\n"
                + "- Giá bạn đang dẫn đầu: " + formattedPrice + "\n"
                + "- Thời gian còn lại: " + remainingText + "\n"
                + "- Thời điểm kết thúc (GMT+7): " + endTimeText + "\n"
                + (auctionUrl.isEmpty() ? "" : "- Theo dõi phiên tại: " + auctionUrl + "\n")
                + "\n" + outbidNote + "\n\n"
                + "---\n"
                + "Email này được gửi tự động từ hệ thống OmniBid, vui lòng không trả lời trực tiếp.\n"
                + "© 2026 OmniBid. Nền tảng đấu giá trực tuyến.\n";

        String bodyContent = "<p style=\"margin:0 0 16px 0;font-size:15px;line-height:24px;color:#334155;\">"
                + "Bạn hiện đang giữ mức giá cao nhất cho phiên đấu giá sắp kết thúc dưới đây:"
                + "</p>"
                + "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" style=\"background-color:#EFF6FF;border:1px solid #BFDBFE;border-radius:10px;margin:0 0 20px 0;\">"
                + "<tr><td style=\"padding:16px 20px;\">"
                + infoRow("Sản phẩm", "<strong>" + escapeHtml(productTitle) + "</strong>")
                + infoRow("Giá bạn đang dẫn đầu", "<strong style=\"color:#1D4ED8;\">" + escapeHtml(formattedPrice) + "</strong>")
                + infoRow("Thời gian còn lại", "<strong style=\"color:#B45309;\">" + escapeHtml(remainingText) + "</strong>")
                + infoRow("Thời điểm kết thúc (GMT+7)", "<strong style=\"color:#0F172A;\">" + escapeHtml(endTimeText) + "</strong>")
                + "</td></tr></table>"
                + (auctionUrl.isEmpty() ? "" :
                "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" style=\"margin:0 0 20px 0;\">"
                        + "<tr><td align=\"center\">"
                        + "<a href=\"" + escapeHtml(auctionUrl) + "\" style=\"display:inline-block;background-color:#1D4ED8;color:#FFFFFF;text-decoration:none;font-size:15px;font-weight:700;padding:12px 24px;border-radius:8px;\">Xem phiên đấu giá ngay</a>"
                        + "</td></tr></table>")
                + noticeBox("#1D4ED8", "Lưu ý trước khi kết thúc", escapeHtml(outbidNote));

        String html = wrapHtml(escapeHtml(preheader), escapeHtml(heading), escapeHtml(name), bodyContent, "#1D4ED8");
        return new RenderedEmail(subject, plainText, html);
    }

    static RenderedEmail renderWatchlistOpeningSoon(EmailService.WatchlistOpeningSoonEmailPayload payload) {
        String name = safeName(payload.recipientName());
        String productTitle = StringUtils.hasText(payload.productTitle()) ? payload.productTitle().trim() : "Sản phẩm đấu giá";
        String priceText = NotificationTemplates.formatCurrency(payload.startPrice());
        String startText = formatDeadline(payload.startTime());
        String url = StringUtils.hasText(payload.auctionUrl()) ? payload.auctionUrl().trim() : "";

        String subject = "[OmniBid] Phiên đấu giá bạn theo dõi sắp bắt đầu";
        String preheader = "Phiên \"" + productTitle + "\" mở lúc " + startText + " (GMT+7).";
        String heading = "Phiên bạn theo dõi sắp mở đấu giá";

        String plainText = "OmniBid — " + heading + "\n\nXin chào " + name + ",\n\n"
                + "Phiên đấu giá bạn đang theo dõi sắp bắt đầu:\n"
                + "- Sản phẩm: " + productTitle + "\n- Giá khởi điểm: " + priceText + "\n"
                + "- Thời gian mở (GMT+7): " + startText + "\n"
                + (url.isEmpty() ? "" : "- Tham gia tại: " + url + "\n")
                + "\n---\nEmail tự động từ OmniBid. © 2026 OmniBid.\n";

        String body = "<p style=\"margin:0 0 16px 0;font-size:15px;line-height:24px;color:#334155;\">"
                + "Phiên đấu giá trong danh sách theo dõi của bạn sắp chính thức bắt đầu:</p>"
                + "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" style=\"background-color:#EFF6FF;border:1px solid #BFDBFE;border-radius:10px;margin:0 0 20px 0;\">"
                + "<tr><td style=\"padding:16px 20px;\">"
                + infoRow("Sản phẩm", "<strong>" + escapeHtml(productTitle) + "</strong>")
                + infoRow("Giá khởi điểm", "<strong style=\"color:#1D4ED8;\">" + escapeHtml(priceText) + "</strong>")
                + infoRow("Giờ mở phiên (GMT+7)", "<strong>" + escapeHtml(startText) + "</strong>")
                + "</td></tr></table>"
                + ctaButton(url, "Xem phiên đấu giá");

        return new RenderedEmail(subject, plainText, wrapHtml(escapeHtml(preheader), escapeHtml(heading), escapeHtml(name), body, "#1D4ED8"));
    }

    static RenderedEmail renderNewReview(EmailService.NewReviewEmailPayload payload) {
        String name = safeName(payload.recipientName());
        String reviewer = StringUtils.hasText(payload.reviewerName()) ? payload.reviewerName().trim() : "Đối tác giao dịch";
        String comment = StringUtils.hasText(payload.comment()) ? payload.comment().trim() : "(Không có nhận xét kèm theo)";
        String url = StringUtils.hasText(payload.orderUrl()) ? payload.orderUrl().trim() : "";

        String subject = "[OmniBid] Bạn vừa nhận đánh giá " + payload.rating() + "/5 sao cho đơn #" + payload.orderId();
        String preheader = reviewer + " vừa đánh giá " + payload.rating() + "/5 sao cho đơn #" + payload.orderId() + ".";
        String heading = "Bạn vừa nhận được đánh giá mới";

        String plainText = "OmniBid — " + heading + "\n\nXin chào " + name + ",\n\n"
                + reviewer + " vừa gửi đánh giá cho đơn hàng #" + payload.orderId() + ":\n"
                + "- Số sao: " + payload.rating() + "/5\n- Nhận xét: " + comment + "\n"
                + (url.isEmpty() ? "" : "- Xem chi tiết: " + url + "\n")
                + "\n---\nEmail tự động từ OmniBid. © 2026 OmniBid.\n";

        String body = "<p style=\"margin:0 0 16px 0;font-size:15px;line-height:24px;color:#334155;\">"
                + "<strong>" + escapeHtml(reviewer) + "</strong> vừa gửi đánh giá mới cho đơn hàng <strong>#" + payload.orderId() + "</strong>:</p>"
                + "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" style=\"background-color:#F8FAFC;border:1px solid #E2E8F0;border-radius:10px;margin:0 0 20px 0;\">"
                + "<tr><td style=\"padding:16px 20px;\">"
                + infoRow("Đánh giá", "<strong style=\"color:#D97706;\">" + payload.rating() + "/5 sao</strong>")
                + infoRow("Nhận xét", escapeHtml(comment))
                + "</td></tr></table>"
                + ctaButton(url, "Xem chi tiết đơn hàng");

        return new RenderedEmail(subject, plainText, wrapHtml(escapeHtml(preheader), escapeHtml(heading), escapeHtml(name), body, "#1D4ED8"));
    }

    static RenderedEmail renderSavedSearchMatch(EmailService.SavedSearchMatchEmailPayload payload) {
        String name = safeName(payload.recipientName());
        String label = StringUtils.hasText(payload.searchLabel()) ? payload.searchLabel().trim() : "Bộ lọc đã lưu";
        String productTitle = StringUtils.hasText(payload.productTitle()) ? payload.productTitle().trim() : "Sản phẩm đấu giá";
        String priceText = NotificationTemplates.formatCurrency(payload.currentPrice());
        String endText = formatDeadline(payload.endTime());
        String url = StringUtils.hasText(payload.auctionUrl()) ? payload.auctionUrl().trim() : "";

        String subject = "[OmniBid] Phiên mới khớp tìm kiếm \"" + label + "\"";
        String preheader = productTitle + " (" + priceText + ") vừa mở khớp bộ lọc \"" + label + "\".";
        String heading = "Có phiên đấu giá mới khớp tìm kiếm của bạn";

        String plainText = "OmniBid — " + heading + "\n\nXin chào " + name + ",\n\n"
                + "Phiên đấu giá mới vừa mở khớp với bộ lọc \"" + label + "\":\n"
                + "- Sản phẩm: " + productTitle + "\n- Giá hiện tại: " + priceText + "\n"
                + "- Kết thúc (GMT+7): " + endText + "\n"
                + (url.isEmpty() ? "" : "- Xem phiên: " + url + "\n")
                + "\n---\nEmail tự động từ OmniBid. © 2026 OmniBid.\n";

        String body = "<p style=\"margin:0 0 16px 0;font-size:15px;line-height:24px;color:#334155;\">"
                + "Phiên đấu giá mới khớp với tìm kiếm đã lưu <strong>\"" + escapeHtml(label) + "\"</strong>:</p>"
                + "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" style=\"background-color:#EFF6FF;border:1px solid #BFDBFE;border-radius:10px;margin:0 0 20px 0;\">"
                + "<tr><td style=\"padding:16px 20px;\">"
                + infoRow("Sản phẩm", "<strong>" + escapeHtml(productTitle) + "</strong>")
                + infoRow("Giá hiện tại", "<strong style=\"color:#1D4ED8;\">" + escapeHtml(priceText) + "</strong>")
                + infoRow("Kết thúc (GMT+7)", "<strong>" + escapeHtml(endText) + "</strong>")
                + "</td></tr></table>"
                + ctaButton(url, "Xem phiên đấu giá");

        return new RenderedEmail(subject, plainText, wrapHtml(escapeHtml(preheader), escapeHtml(heading), escapeHtml(name), body, "#1D4ED8"));
    }

    private static String ctaButton(String url, String label) {
        if (!StringUtils.hasText(url)) {
            return "";
        }
        return "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" style=\"margin:0 0 12px 0;\">"
                + "<tr><td align=\"center\">"
                + "<a href=\"" + escapeHtml(url) + "\" style=\"display:inline-block;background-color:#1D4ED8;color:#FFFFFF;text-decoration:none;font-size:15px;font-weight:700;padding:12px 24px;border-radius:8px;\">"
                + escapeHtml(label) + "</a></td></tr></table>";
    }

    private static String infoRow(String label, String htmlValue) {
        return "<div style=\"font-size:14px;line-height:22px;color:#334155;margin:0 0 6px 0;\">"
                + "<span style=\"color:#64748B;\">" + escapeHtml(label) + ":</span> " + htmlValue
                + "</div>";
    }

    private static String noticeBox(String borderColor, String title, String escapedBody) {
        return "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\">"
                + "<tr><td style=\"background-color:#F8FAFC;border-left:3px solid " + borderColor + ";border-radius:6px;padding:14px 16px;\">"
                + "<div style=\"font-size:13px;line-height:20px;font-weight:700;color:#0F172A;margin:0 0 4px 0;\">" + escapeHtml(title) + "</div>"
                + "<div style=\"font-size:13px;line-height:20px;color:#475569;margin:0;\">" + escapedBody + "</div>"
                + "</td></tr></table>";
    }

    private static String wrapHtml(
            String escapedPreheader,
            String escapedHeading,
            String escapedName,
            String bodyHtml,
            String accentColor
    ) {
        return "<!DOCTYPE html>"
                + "<html lang=\"vi\">"
                + "<head><meta charset=\"UTF-8\"><meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">"
                + "<title>" + escapedHeading + "</title></head>"
                + "<body style=\"margin:0;padding:0;background-color:#F4F6FB;font-family:" + SYSTEM_FONT + ";color:#0F172A;\">"
                + "<div style=\"display:none;font-size:1px;line-height:1px;max-height:0;max-width:0;opacity:0;overflow:hidden;mso-hide:all;\">"
                + escapedPreheader + "</div>"
                + "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" style=\"background-color:#F4F6FB;width:100%;margin:0;padding:32px 16px;\">"
                + "<tr><td align=\"center\">"
                + "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" style=\"max-width:560px;width:100%;background-color:#FFFFFF;border:1px solid #E2E8F0;border-radius:12px;overflow:hidden;\">"
                + "<tr><td style=\"height:4px;line-height:4px;font-size:4px;background-color:" + accentColor + ";\">&nbsp;</td></tr>"
                + "<tr><td style=\"padding:24px 32px 16px 32px;border-bottom:1px solid #F1F5F9;\">"
                + "<table role=\"presentation\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\"><tr>"
                + "<td width=\"32\" height=\"32\" align=\"center\" valign=\"middle\" style=\"width:32px;height:32px;background-color:#1D4ED8;border-radius:8px;color:#FFFFFF;font-family:" + SYSTEM_FONT + ";font-size:14px;font-weight:700;line-height:32px;\">OB</td>"
                + "<td style=\"padding-left:10px;font-family:" + SYSTEM_FONT + ";font-size:18px;font-weight:700;color:#0F172A;\">OmniBid</td>"
                + "</tr></table></td></tr>"
                + "<tr><td style=\"padding:28px 32px 24px 32px;\">"
                + "<div style=\"font-size:20px;line-height:28px;font-weight:700;color:#0F172A;margin:0 0 16px 0;\">" + escapedHeading + "</div>"
                + "<p style=\"margin:0 0 12px 0;font-size:15px;line-height:24px;color:#1E293B;\">Xin chào <strong>" + escapedName + "</strong>,</p>"
                + bodyHtml
                + "</td></tr>"
                + "<tr><td style=\"padding:20px 32px 24px 32px;border-top:1px solid #E2E8F0;background-color:#FFFFFF;\">"
                + "<p style=\"margin:0 0 6px 0;font-size:12px;line-height:18px;color:#64748B;\">Email này được gửi tự động từ hệ thống OmniBid, vui lòng không trả lời trực tiếp.</p>"
                + "<p style=\"margin:0;font-size:12px;line-height:18px;color:#64748B;\">&copy; 2026 OmniBid. Nền tảng đấu giá trực tuyến.</p>"
                + "</td></tr></table></td></tr></table></body></html>";
    }

    private static String safeName(String recipientName) {
        return StringUtils.hasText(recipientName) ? recipientName.trim() : "bạn";
    }

    private static String formatDeadline(Instant deadline) {
        return deadline != null ? DEADLINE_FORMATTER.format(deadline) : "";
    }

    private static String escapeHtml(String value) {
        return HtmlUtils.htmlEscape(value != null ? value : "", StandardCharsets.UTF_8.name());
    }
}
