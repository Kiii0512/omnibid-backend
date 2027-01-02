package com.omnibid.config;

import com.omnibid.security.CustomAccessDeniedHandler;
import com.omnibid.security.JwtAuthenticationEntryPoint;
import com.omnibid.security.JwtAuthenticationFilter;
import com.omnibid.security.PublicEndpointMatcher;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(MockitoExtension.class)
class SecurityConfigTest {

    @Mock
    private JwtAuthenticationFilter jwtAuthenticationFilter;

    @Mock
    private JwtAuthenticationEntryPoint authenticationEntryPoint;

    @Mock
    private CustomAccessDeniedHandler accessDeniedHandler;

    @Mock
    private UserDetailsService userDetailsService;

    @Mock
    private PublicEndpointMatcher publicEndpointMatcher;

    @Test
    @DisplayName("corsConfigurationSource exposes Retry-After and Date headers for cross-origin responses")
    void corsConfigurationSource_ExposesRetryAfterAndDate() throws Exception {
        AppProperties appProperties = new AppProperties();
        SecurityConfig securityConfig = new SecurityConfig(
                jwtAuthenticationFilter,
                authenticationEntryPoint,
                accessDeniedHandler,
                userDetailsService,
                publicEndpointMatcher,
                appProperties
        );

        CorsConfigurationSource source = securityConfig.corsConfigurationSource();
        MockHttpServletRequest configRequest = new MockHttpServletRequest("GET", "/api/v1/categories");
        CorsConfiguration corsConfig = source.getCorsConfiguration(configRequest);

        assertThat(corsConfig).isNotNull();
        assertThat(corsConfig.getExposedHeaders())
                .containsExactlyInAnyOrder("Retry-After", "Date", "Content-Disposition", "X-Export-Truncated");

        CorsFilter corsFilter = new CorsFilter(source);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/categories");
        request.addHeader(HttpHeaders.ORIGIN, "http://localhost:3000");
        MockHttpServletResponse response = new MockHttpServletResponse();

        corsFilter.doFilter(request, response, (req, res) -> {});

        assertThat(response.getHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN)).isEqualTo("http://localhost:3000");
        assertThat(response.getHeader(HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS))
                .contains("Retry-After")
                .contains("Date")
                .contains("Content-Disposition")
                .contains("X-Export-Truncated");
    }

    @Test
    @DisplayName("PublicEndpointMatcher phân tách đúng endpoint public và endpoint bắt buộc xác thực")
    void publicEndpointMatcher_SeparatesLogoutAndLogoutAll() {
        PublicEndpointMatcher matcher = new PublicEndpointMatcher();

        assertThat(matcher.matches(new MockHttpServletRequest("POST", "/api/v1/auth/logout"))).isTrue();
        assertThat(matcher.matches(new MockHttpServletRequest("POST", "/api/v1/auth/google"))).isTrue();
        assertThat(matcher.matches(new MockHttpServletRequest("POST", "/api/v1/auth/forgot-password"))).isTrue();
        assertThat(matcher.matches(new MockHttpServletRequest("POST", "/api/v1/auth/reset-password"))).isTrue();

        assertThat(matcher.matches(new MockHttpServletRequest("POST", "/api/v1/auth/logout-all"))).isFalse();
        assertThat(matcher.matches(new MockHttpServletRequest("POST", "/api/v1/auth/verify-email"))).isFalse();
        assertThat(matcher.matches(new MockHttpServletRequest("POST", "/api/v1/auth/verify-email/resend"))).isFalse();
        assertThat(matcher.matches(new MockHttpServletRequest("POST", "/api/v1/users/me/set-password"))).isFalse();
    }
}
