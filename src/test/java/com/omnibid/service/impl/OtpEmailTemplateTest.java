package com.omnibid.service.impl;

import com.omnibid.config.AppProperties;
import com.omnibid.enums.AuthActionTokenType;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mail.javamail.JavaMailSender;

import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OtpEmailTemplateTest {

    @Test
    @DisplayName("Render EMAIL_VERIFY: tiêu đề không lộ OTP, có preheader, mã 6 số, TTL đúng, không SVG/flex/grid, có plain text")
    void render_EmailVerify_ProducesValidMultipartContent() {
        OtpEmailTemplate.RenderedEmail email = OtpEmailTemplate.render(
                "Nguyen Van A",
                AuthActionTokenType.EMAIL_VERIFY,
                "482910",
                10L
        );

        assertThat(email.subject()).isEqualTo("[OmniBid] Xác minh địa chỉ email của bạn");
        assertThat(email.subject()).doesNotContain("482910");

        assertThat(email.plainText()).isNotBlank();
        assertThat(email.plainText()).contains("482910", "10", "Nguyen Van A");

        assertThat(email.html()).contains("482910");
        assertThat(email.html()).contains("10 phút");
        assertThat(email.html()).contains("Mã xác minh OmniBid của bạn có hiệu lực trong 10 phút.");
        assertThat(email.html()).contains("#1D4ED8", "#EFF6FF", "#BFDBFE", "#1E3A8A");
        assertThat(email.html()).contains("© 2026 OmniBid. Nền tảng đấu giá trực tuyến.".replace("©", "&copy;"));
        assertThat(email.html().toLowerCase()).doesNotContain("<svg", "display:flex", "display:grid");
    }

    @Test
    @DisplayName("Render PASSWORD_RESET: tiêu đề riêng không lộ OTP, cảnh báo bảo mật màu #F59E0B và TTL động")
    void render_PasswordReset_UsesResetCopyAndWarningAccent() {
        OtpEmailTemplate.RenderedEmail email = OtpEmailTemplate.render(
                "Tran Thi B",
                AuthActionTokenType.PASSWORD_RESET,
                "739201",
                15L
        );

        assertThat(email.subject()).isEqualTo("[OmniBid] Đặt lại mật khẩu tài khoản");
        assertThat(email.subject()).doesNotContain("739201");

        assertThat(email.plainText()).isNotBlank().contains("739201", "15");
        assertThat(email.html()).contains("739201", "15 phút");
        assertThat(email.html()).contains("Mã đặt lại mật khẩu OmniBid của bạn có hiệu lực trong 15 phút.");
        assertThat(email.html()).contains("border-left:3px solid #F59E0B");
        assertThat(email.html()).contains("kiểm tra ngay bảo mật tài khoản");
        assertThat(email.html().toLowerCase()).doesNotContain("<svg");
    }

    @Test
    @DisplayName("Escape đúng HTML trong tên người dùng chứa <script>, <b> và &")
    void render_EscapesHtmlInRecipientName() {
        String maliciousName = "<script>alert('xss')</script> & <b>Admin</b>";

        OtpEmailTemplate.RenderedEmail email = OtpEmailTemplate.render(
                maliciousName,
                AuthActionTokenType.EMAIL_VERIFY,
                "123456",
                10L
        );

        assertThat(email.html()).doesNotContain("<script>");
        assertThat(email.html()).doesNotContain("<b>Admin</b>");
        assertThat(email.html()).contains("&lt;script&gt;alert(&#39;xss&#39;)&lt;/script&gt; &amp; &lt;b&gt;Admin&lt;/b&gt;");
    }

    @Test
    @DisplayName("SmtpEmailService gửi MimeMessage multipart UTF-8 (plain text + HTML) thành công")
    void smtpEmailService_SendsMultipartMimeMessage() throws Exception {
        JavaMailSender mailSender = mock(JavaMailSender.class);
        MimeMessage mimeMessage = new MimeMessage(Session.getInstance(new Properties()));
        when(mailSender.createMimeMessage()).thenReturn(mimeMessage);

        AppProperties appProperties = new AppProperties();
        appProperties.getMail().setFrom("OmniBid <no-reply@omnibid.local>");

        SmtpEmailService service = new SmtpEmailService(mailSender, appProperties);
        service.sendOtpEmail("user@example.com", "Buyer One", AuthActionTokenType.EMAIL_VERIFY, "908172", 10L);

        verify(mailSender).send(mimeMessage);
        mimeMessage.saveChanges();
        assertThat(mimeMessage.getSubject()).isEqualTo("[OmniBid] Xác minh địa chỉ email của bạn");
        assertThat(mimeMessage.getContentType()).containsIgnoringCase("multipart");
    }
}
