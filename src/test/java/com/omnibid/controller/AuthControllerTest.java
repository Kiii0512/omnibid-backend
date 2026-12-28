package com.omnibid.controller;

import com.omnibid.common.GlobalExceptionHandler;
import com.omnibid.config.AppProperties;
import com.omnibid.dto.auth.ForgotPasswordRequest;
import com.omnibid.dto.auth.GoogleLoginRequest;
import com.omnibid.dto.auth.LoginResponse;
import com.omnibid.dto.auth.ResetPasswordRequest;
import com.omnibid.dto.auth.VerifyEmailRequest;
import com.omnibid.dto.user.UserProfileResponse;
import com.omnibid.dto.user.UserSummary;
import com.omnibid.entity.User;
import com.omnibid.enums.UserRole;
import com.omnibid.enums.UserStatus;
import com.omnibid.security.ClientIpResolver;
import com.omnibid.security.CustomUserDetails;
import com.omnibid.security.RefreshTokenCookieHelper;
import com.omnibid.service.AuthService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

import java.time.Instant;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class AuthControllerTest {

    private MockMvc mockMvc;

    @Mock
    private AuthService authService;

    @Mock
    private ClientIpResolver clientIpResolver;

    private CustomUserDetails mockUserDetails;

    @BeforeEach
    void setUp() {
        AppProperties appProperties = new AppProperties();
        RefreshTokenCookieHelper cookieHelper = new RefreshTokenCookieHelper(appProperties);
        AuthController authController = new AuthController(authService, clientIpResolver, cookieHelper);

        User user = User.builder()
                .id(7L)
                .email("buyer@example.com")
                .fullName("Buyer One")
                .role(UserRole.USER)
                .status(UserStatus.ACTIVE)
                .build();
        mockUserDetails = new CustomUserDetails(user);

        HandlerMethodArgumentResolver authResolver = new HandlerMethodArgumentResolver() {
            @Override
            public boolean supportsParameter(MethodParameter parameter) {
                return parameter.hasParameterAnnotation(AuthenticationPrincipal.class);
            }

            @Override
            public Object resolveArgument(MethodParameter parameter,
                                          ModelAndViewContainer mavContainer,
                                          NativeWebRequest webRequest,
                                          WebDataBinderFactory binderFactory) {
                return mockUserDetails;
            }
        };

        mockMvc = MockMvcBuilders.standaloneSetup(authController)
                .setCustomArgumentResolvers(authResolver)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("POST /api/v1/auth/logout đọc refresh cookie, gọi logout(rawToken) và xóa cookie Max-Age=0")
    void logout_WithCookie_RevokesCurrentDeviceAndClearsCookie() throws Exception {
        mockMvc.perform(post("/api/v1/auth/logout")
                        .cookie(new Cookie("omnibid_refresh_token", "raw-token-device-a")))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("omnibid_refresh_token=")))
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("Max-Age=0")))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.message").value("Đăng xuất thành công khỏi thiết bị hiện tại"));

        verify(authService).logout("raw-token-device-a");
    }

    @Test
    @DisplayName("POST /api/v1/auth/logout khi thiếu cookie vẫn idempotent 200 và xóa cookie")
    void logout_WithoutCookie_IsIdempotentAndClearsCookie() throws Exception {
        mockMvc.perform(post("/api/v1/auth/logout"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("Max-Age=0")))
                .andExpect(jsonPath("$.success").value(true));

        verify(authService).logout(null);
    }

    @Test
    @DisplayName("POST /api/v1/auth/logout-all gọi logoutAll(userId) và xóa cookie")
    void logoutAll_Authenticated_RevokesAllDevicesAndClearsCookie() throws Exception {
        mockMvc.perform(post("/api/v1/auth/logout-all"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("Max-Age=0")))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.message")
                        .value("Đăng xuất thành công, mọi phiên đăng nhập của tài khoản đã kết thúc"));

        verify(authService).logoutAll(7L);
    }

    @Test
    @DisplayName("POST /api/v1/auth/google set HttpOnly refresh cookie và trả LoginResponse kèm emailVerified/hasPassword")
    void loginWithGoogle_ReturnsLoginResponseAndSetsRefreshCookie() throws Exception {
        UserSummary summary = new UserSummary(
                7L, "Google User", "g@example.com", UserRole.USER, UserStatus.ACTIVE, null, true, false
        );
        LoginResponse loginResponse = new LoginResponse(
                "google-access-token", "Bearer", 900L, Instant.parse("2026-12-28T10:15:00Z"), UserRole.USER, summary
        );
        when(authService.loginWithGoogle(new GoogleLoginRequest("google-id-token")))
                .thenReturn(new AuthService.AuthSession(loginResponse, "google-raw-rt"));

        mockMvc.perform(post("/api/v1/auth/google")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"idToken\":\"google-id-token\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("omnibid_refresh_token=google-raw-rt")))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.accessToken").value("google-access-token"))
                .andExpect(jsonPath("$.data.user.emailVerified").value(true))
                .andExpect(jsonPath("$.data.user.hasPassword").value(false));
    }

    @Test
    @DisplayName("POST /api/v1/auth/verify-email trả UserProfileResponse với emailVerified=true")
    void verifyEmail_ReturnsVerifiedProfile() throws Exception {
        UserProfileResponse profile = new UserProfileResponse(
                7L, "Buyer One", "buyer@example.com", null, null, null,
                UserRole.USER, UserStatus.ACTIVE, Instant.parse("2026-12-28T10:00:00Z"), true, true
        );
        when(authService.verifyEmail(7L, new VerifyEmailRequest("123456"))).thenReturn(profile);

        mockMvc.perform(post("/api/v1/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"123456\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.emailVerified").value(true));
    }

    @Test
    @DisplayName("POST /api/v1/auth/forgot-password luôn trả 200 cùng message chống dò email")
    void forgotPassword_ReturnsAntiEnumerationMessage() throws Exception {
        when(clientIpResolver.resolve(any())).thenReturn("127.0.0.1");

        mockMvc.perform(post("/api/v1/auth/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"buyer@example.com\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.message")
                        .value("Nếu email tồn tại trong hệ thống, mã xác nhận 6 chữ số đã được gửi."));

        verify(authService).forgotPassword(eq(new ForgotPasswordRequest("buyer@example.com")), eq("127.0.0.1"));
    }

    @Test
    @DisplayName("POST /api/v1/auth/reset-password gọi resetPassword và xóa cookie refresh")
    void resetPassword_ClearsCookieAndReturns200() throws Exception {
        mockMvc.perform(post("/api/v1/auth/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"buyer@example.com\",\"code\":\"123456\",\"newPassword\":\"NewPass123\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("Max-Age=0")))
                .andExpect(jsonPath("$.success").value(true));

        verify(authService).resetPassword(new ResetPasswordRequest("buyer@example.com", "123456", "NewPass123"));
    }
}
