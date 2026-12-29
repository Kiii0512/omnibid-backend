package com.omnibid.service.impl;

import com.omnibid.service.EmailService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class NotificationEmailTemplateTest {

    @Test
    @DisplayName("renderWinnerPayment: định dạng giờ GMT+7 dd/MM/yyyy HH:mm, escape XSS, chứa link thanh toán và không chứa SVG")
    void renderWinnerPayment_FormatsVietnamTimeEscapesHtmlAndContainsOrderLink() {
        // 2026-12-30T10:30:00Z = 30/12/2026 17:30 GMT+7
        EmailService.WinnerPaymentEmailPayload payload = new EmailService.WinnerPaymentEmailPayload(
                "buyer@example.com",
                "<script>alert(1)</script> Minh",
                "Đồng hồ <b>Seiko</b> & Omega",
                BigDecimal.valueOf(2_500_000),
                88L,
                Instant.parse("2026-12-30T10:30:00Z"),
                "https://omnibid.vn/orders/88",
                3
        );

        NotificationEmailTemplate.RenderedEmail rendered = NotificationEmailTemplate.renderWinnerPayment(payload);

        assertThat(rendered.subject()).contains("thắng đấu giá");
        assertThat(rendered.plainText()).contains("30/12/2026 17:30").contains("2.500.000 ₫").contains("https://omnibid.vn/orders/88");
        assertThat(rendered.html())
                .contains("30/12/2026 17:30")
                .contains("2.500.000 ₫")
                .contains("https://omnibid.vn/orders/88")
                .contains("&lt;script&gt;")
                .contains("&lt;b&gt;Seiko&lt;/b&gt; &amp; Omega")
                .doesNotContain("<script>")
                .doesNotContain("<svg");
    }

    @Test
    @DisplayName("renderAccountWarning và renderAccountBanned hiển thị đúng cảnh báo/lý do khóa và escape HTML")
    void renderModerationEmails_EscapeHtmlAndIncludeDetails() {
        EmailService.AccountModerationEmailPayload warn = new EmailService.AccountModerationEmailPayload(
                "buyer@example.com", "A & B", 2, 3, "Đơn hàng #12 quá hạn", null
        );
        NotificationEmailTemplate.RenderedEmail warnMail = NotificationEmailTemplate.renderAccountWarning(warn);
        assertThat(warnMail.subject()).contains("2/3");
        assertThat(warnMail.html()).contains("2/3").contains("A &amp; B").doesNotContain("<svg");

        EmailService.AccountModerationEmailPayload ban = new EmailService.AccountModerationEmailPayload(
                "buyer@example.com", "<b>User</b>", 3, 3, "Đơn hàng #15 quá hạn", "Tự động khóa do đạt 3/3 cảnh báo"
        );
        NotificationEmailTemplate.RenderedEmail banMail = NotificationEmailTemplate.renderAccountBanned(ban);
        assertThat(banMail.subject()).contains("khóa");
        assertThat(banMail.html()).contains("Tự động khóa do đạt 3/3 cảnh báo").contains("&lt;b&gt;User&lt;/b&gt;").doesNotContain("<svg");
    }

    @Test
    @DisplayName("renderLeaderEndingSoon: chứa giờ VN dd/MM/yyyy HH:mm:ss, giá VND, URL /auctions/{id}, escape XSS và không chứa SVG")
    void renderLeaderEndingSoon_FormatsVietnamTimePriceUrlAndEscapesHtml() {
        // 2026-12-30T10:30:45Z = 30/12/2026 17:30:45 GMT+7
        EmailService.LeaderEndingSoonEmailPayload payload = new EmailService.LeaderEndingSoonEmailPayload(
                "leader@example.com",
                "<script>x</script> Cường",
                42L,
                "Đồng hồ <b>Omega</b> Speedmaster",
                BigDecimal.valueOf(12_500_000),
                Instant.parse("2026-12-30T10:30:45Z"),
                "~2 giờ",
                "https://omnibid.vn/auctions/42"
        );

        NotificationEmailTemplate.RenderedEmail rendered = NotificationEmailTemplate.renderLeaderEndingSoon(payload);

        assertThat(rendered.subject()).isEqualTo("[OmniBid] Phiên đấu giá bạn đang dẫn đầu sắp kết thúc");
        assertThat(rendered.plainText())
                .contains("30/12/2026 17:30:45")
                .contains("12.500.000 ₫")
                .contains("~2 giờ")
                .contains("https://omnibid.vn/auctions/42");
        assertThat(rendered.html())
                .contains("30/12/2026 17:30:45")
                .contains("12.500.000 ₫")
                .contains("~2 giờ")
                .contains("https://omnibid.vn/auctions/42")
                .contains("&lt;script&gt;x&lt;/script&gt;")
                .contains("&lt;b&gt;Omega&lt;/b&gt;")
                .doesNotContain("<script>")
                .doesNotContain("<svg");
    }
}
