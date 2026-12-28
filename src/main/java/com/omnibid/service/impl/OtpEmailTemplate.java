package com.omnibid.service.impl;

import com.omnibid.enums.AuthActionTokenType;
import org.springframework.util.StringUtils;
import org.springframework.web.util.HtmlUtils;

import java.nio.charset.StandardCharsets;

final class OtpEmailTemplate {

    private static final String SYSTEM_FONT =
            "-apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, Arial, sans-serif";
    private static final String MONO_FONT =
            "ui-monospace, SFMono-Regular, Menlo, Consolas, monospace";

    record RenderedEmail(String subject, String plainText, String html) {}

    private OtpEmailTemplate() {}

    static RenderedEmail render(String recipientName, AuthActionTokenType tokenType, String code, long ttlMinutes) {
        long safeTtl = Math.max(1L, ttlMinutes);
        String cleanName = StringUtils.hasText(recipientName) ? recipientName.trim() : "bạn";
        String safeCode = code != null ? code.trim() : "";

        String subject = buildSubject(tokenType);
        String preheader = buildPreheader(tokenType, safeTtl);
        String heading = buildHeading(tokenType);
        String introText = buildIntroText(tokenType);
        String securityNoteText = buildSecurityNote(tokenType);
        String securityBorderColor = tokenType == AuthActionTokenType.PASSWORD_RESET ? "#F59E0B" : "#1D4ED8";

        String plainText = buildPlainText(cleanName, heading, introText, safeCode, safeTtl, securityNoteText);
        String html = buildHtml(
                escapeHtml(preheader),
                escapeHtml(cleanName),
                escapeHtml(heading),
                escapeHtml(introText),
                escapeHtml(safeCode),
                safeTtl,
                escapeHtml(securityNoteText),
                securityBorderColor
        );

        return new RenderedEmail(subject, plainText, html);
    }

    private static String escapeHtml(String value) {
        return HtmlUtils.htmlEscape(value, StandardCharsets.UTF_8.name());
    }

    private static String buildSubject(AuthActionTokenType tokenType) {
        return switch (tokenType) {
            case EMAIL_VERIFY -> "[OmniBid] Xác minh địa chỉ email của bạn";
            case PASSWORD_RESET -> "[OmniBid] Đặt lại mật khẩu tài khoản";
        };
    }

    private static String buildPreheader(AuthActionTokenType tokenType, long ttlMinutes) {
        return switch (tokenType) {
            case EMAIL_VERIFY -> "Mã xác minh OmniBid của bạn có hiệu lực trong " + ttlMinutes + " phút.";
            case PASSWORD_RESET -> "Mã đặt lại mật khẩu OmniBid của bạn có hiệu lực trong " + ttlMinutes + " phút.";
        };
    }

    private static String buildHeading(AuthActionTokenType tokenType) {
        return switch (tokenType) {
            case EMAIL_VERIFY -> "Xác minh địa chỉ email của bạn";
            case PASSWORD_RESET -> "Đặt lại mật khẩu tài khoản";
        };
    }

    private static String buildIntroText(AuthActionTokenType tokenType) {
        return switch (tokenType) {
            case EMAIL_VERIFY -> "Cảm ơn bạn đã sử dụng OmniBid. Vui lòng nhập mã xác minh 6 chữ số dưới đây để hoàn tất kích hoạt email và tham gia đặt giá hoặc đăng bán sản phẩm:";
            case PASSWORD_RESET -> "Chúng tôi đã nhận được yêu cầu đặt lại mật khẩu cho tài khoản OmniBid của bạn. Vui lòng nhập mã xác nhận 6 chữ số dưới đây để tạo mật khẩu mới:";
        };
    }

    private static String buildSecurityNote(AuthActionTokenType tokenType) {
        return switch (tokenType) {
            case EMAIL_VERIFY -> "Không chia sẻ mã xác minh này cho bất kỳ ai, kể cả nhân viên hỗ trợ. Nếu bạn không tạo tài khoản trên OmniBid, bạn có thể bỏ qua email này một cách an toàn.";
            case PASSWORD_RESET -> "Không chia sẻ mã này cho bất kỳ ai. Nếu bạn không gửi yêu cầu đặt lại mật khẩu, vui lòng bỏ qua email này và kiểm tra ngay bảo mật tài khoản của bạn (đổi mật khẩu hoặc đăng xuất khỏi mọi thiết bị).";
        };
    }

    private static String buildPlainText(
            String cleanName,
            String heading,
            String introText,
            String code,
            long ttlMinutes,
            String securityNote
    ) {
        return "OmniBid — " + heading + "\n\n"
                + "Xin chào " + cleanName + ",\n\n"
                + introText + "\n\n"
                + "Mã xác nhận (OTP): " + code + "\n"
                + "Thời hạn hiệu lực: " + ttlMinutes + " phút (chỉ sử dụng một lần).\n\n"
                + "Lưu ý bảo mật: " + securityNote + "\n\n"
                + "---\n"
                + "Email này được gửi tự động từ hệ thống OmniBid, vui lòng không trả lời trực tiếp.\n"
                + "© 2026 OmniBid. Nền tảng đấu giá trực tuyến.\n";
    }

    private static String buildHtml(
            String escapedPreheader,
            String escapedName,
            String escapedHeading,
            String escapedIntro,
            String escapedCode,
            long ttlMinutes,
            String escapedSecurityNote,
            String securityBorderColor
    ) {
        return "<!DOCTYPE html>"
                + "<html lang=\"vi\">"
                + "<head>"
                + "<meta charset=\"UTF-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">"
                + "<title>" + escapedHeading + "</title>"
                + "</head>"
                + "<body style=\"margin:0;padding:0;background-color:#F4F6FB;font-family:" + SYSTEM_FONT + ";color:#0F172A;\">"
                + "<div style=\"display:none;font-size:1px;line-height:1px;max-height:0;max-width:0;opacity:0;overflow:hidden;mso-hide:all;\">"
                + escapedPreheader
                + "</div>"
                + "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" style=\"background-color:#F4F6FB;width:100%;margin:0;padding:32px 16px;\">"
                + "<tr><td align=\"center\">"
                + "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" style=\"max-width:560px;width:100%;background-color:#FFFFFF;border:1px solid #E2E8F0;border-radius:12px;overflow:hidden;\">"
                // Top accent bar 4px
                + "<tr><td style=\"height:4px;line-height:4px;font-size:4px;background-color:#1D4ED8;\">&nbsp;</td></tr>"
                // Header with OB badge + OmniBid wordmark
                + "<tr><td style=\"padding:24px 32px 16px 32px;border-bottom:1px solid #F1F5F9;\">"
                + "<table role=\"presentation\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\"><tr>"
                + "<td width=\"32\" height=\"32\" align=\"center\" valign=\"middle\" style=\"width:32px;height:32px;background-color:#1D4ED8;border-radius:8px;color:#FFFFFF;font-family:" + SYSTEM_FONT + ";font-size:14px;font-weight:700;letter-spacing:0.5px;line-height:32px;\">OB</td>"
                + "<td style=\"padding-left:10px;font-family:" + SYSTEM_FONT + ";font-size:18px;font-weight:700;color:#0F172A;letter-spacing:-0.2px;\">OmniBid</td>"
                + "</tr></table>"
                + "</td></tr>"
                // Body content
                + "<tr><td style=\"padding:28px 32px 24px 32px;\">"
                + "<div style=\"font-size:20px;line-height:28px;font-weight:700;color:#0F172A;margin:0 0 16px 0;\">"
                + escapedHeading
                + "</div>"
                + "<p style=\"margin:0 0 12px 0;font-size:15px;line-height:24px;color:#1E293B;\">"
                + "Xin chào <strong>" + escapedName + "</strong>,"
                + "</p>"
                + "<p style=\"margin:0 0 24px 0;font-size:15px;line-height:24px;color:#334155;\">"
                + escapedIntro
                + "</p>"
                // 6-digit OTP box
                + "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" style=\"margin:0 0 20px 0;\">"
                + "<tr><td align=\"center\" style=\"background-color:#EFF6FF;border:1px solid #BFDBFE;border-radius:10px;padding:20px 16px;\">"
                + "<div style=\"font-family:" + MONO_FONT + ";font-size:32px;line-height:40px;font-weight:700;letter-spacing:8px;color:#1E3A8A;margin:0;padding-left:8px;\">"
                + escapedCode
                + "</div>"
                + "</td></tr></table>"
                // TTL notice
                + "<p style=\"margin:0 0 24px 0;font-size:14px;line-height:22px;color:#475569;text-align:center;\">"
                + "Mã có hiệu lực trong <strong style=\"color:#0F172A;\">" + ttlMinutes + " phút</strong> và chỉ sử dụng được một lần."
                + "</p>"
                // Security notice box
                + "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\">"
                + "<tr><td style=\"background-color:#F8FAFC;border-left:3px solid " + securityBorderColor + ";border-radius:6px;padding:14px 16px;\">"
                + "<div style=\"font-size:13px;line-height:20px;font-weight:700;color:#0F172A;margin:0 0 4px 0;\">Lưu ý bảo mật</div>"
                + "<div style=\"font-size:13px;line-height:20px;color:#475569;margin:0;\">"
                + escapedSecurityNote
                + "</div>"
                + "</td></tr></table>"
                + "</td></tr>"
                // Footer
                + "<tr><td style=\"padding:20px 32px 24px 32px;border-top:1px solid #E2E8F0;background-color:#FFFFFF;\">"
                + "<p style=\"margin:0 0 6px 0;font-size:12px;line-height:18px;color:#64748B;\">"
                + "Email này được gửi tự động từ hệ thống OmniBid, vui lòng không trả lời trực tiếp."
                + "</p>"
                + "<p style=\"margin:0;font-size:12px;line-height:18px;color:#64748B;\">"
                + "&copy; 2026 OmniBid. Nền tảng đấu giá trực tuyến."
                + "</p>"
                + "</td></tr>"
                + "</table>"
                + "</td></tr></table>"
                + "</body>"
                + "</html>";
    }
}
