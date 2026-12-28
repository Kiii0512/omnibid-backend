package com.omnibid.security;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class NimbusGoogleIdTokenVerifierTest {

    private static final String CLIENT_ID = "test-client-id.apps.googleusercontent.com";

    @Test
    @DisplayName("Xác thực thành công Google id_token hợp lệ")
    void verify_ValidToken_ReturnsVerifiedGoogleUser() {
        JwtDecoder decoder = mock(JwtDecoder.class);
        Jwt jwt = new Jwt(
                "raw-token",
                Instant.now().minusSeconds(10),
                Instant.now().plusSeconds(300),
                Map.of("alg", "RS256"),
                Map.of(
                        "iss", "https://accounts.google.com",
                        "aud", List.of(CLIENT_ID),
                        "sub", "google-12345",
                        "email", "User@Example.com",
                        "email_verified", true,
                        "name", "Nguyen Van A",
                        "picture", "https://lh3.googleusercontent.com/avatar.jpg"
                )
        );
        when(decoder.decode("raw-token")).thenReturn(jwt);

        NimbusGoogleIdTokenVerifier verifier = new NimbusGoogleIdTokenVerifier(CLIENT_ID, decoder);
        GoogleIdTokenVerifier.VerifiedGoogleUser result = verifier.verify("raw-token");

        assertThat(result.sub()).isEqualTo("google-12345");
        assertThat(result.email()).isEqualTo("user@example.com");
        assertThat(result.emailVerified()).isTrue();
        assertThat(result.fullName()).isEqualTo("Nguyen Van A");
        assertThat(result.pictureUrl()).isEqualTo("https://lh3.googleusercontent.com/avatar.jpg");
    }

    @Test
    @DisplayName("Từ chối Google id_token sai aud -> 401 UNAUTHORIZED")
    void verify_WrongAudience_ThrowsUnauthorized() {
        JwtDecoder decoder = mock(JwtDecoder.class);
        Jwt jwt = new Jwt(
                "raw-token",
                Instant.now().minusSeconds(10),
                Instant.now().plusSeconds(300),
                Map.of("alg", "RS256"),
                Map.of(
                        "iss", "https://accounts.google.com",
                        "aud", List.of("other-client-id"),
                        "sub", "google-12345",
                        "email", "user@example.com",
                        "email_verified", true
                )
        );
        when(decoder.decode("raw-token")).thenReturn(jwt);

        NimbusGoogleIdTokenVerifier verifier = new NimbusGoogleIdTokenVerifier(CLIENT_ID, decoder);
        assertThatThrownBy(() -> verifier.verify("raw-token"))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getCode())
                .isEqualTo(ErrorCode.UNAUTHORIZED);
    }

    @Test
    @DisplayName("Từ chối Google id_token có email_verified=false -> 401 UNAUTHORIZED")
    void verify_UnverifiedGoogleEmail_ThrowsUnauthorized() {
        JwtDecoder decoder = mock(JwtDecoder.class);
        Jwt jwt = new Jwt(
                "raw-token",
                Instant.now().minusSeconds(10),
                Instant.now().plusSeconds(300),
                Map.of("alg", "RS256"),
                Map.of(
                        "iss", "https://accounts.google.com",
                        "aud", List.of(CLIENT_ID),
                        "sub", "google-12345",
                        "email", "user@example.com",
                        "email_verified", false
                )
        );
        when(decoder.decode("raw-token")).thenReturn(jwt);

        NimbusGoogleIdTokenVerifier verifier = new NimbusGoogleIdTokenVerifier(CLIENT_ID, decoder);
        assertThatThrownBy(() -> verifier.verify("raw-token"))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getCode())
                .isEqualTo(ErrorCode.UNAUTHORIZED);
    }

    @Test
    @DisplayName("Thiếu google.client-id trả 503 SERVICE_UNAVAILABLE")
    void verify_MissingClientId_ThrowsServiceUnavailable() {
        NimbusGoogleIdTokenVerifier verifier = new NimbusGoogleIdTokenVerifier("", mock(JwtDecoder.class));

        assertThatThrownBy(() -> verifier.verify("raw-token"))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getCode())
                .isEqualTo(ErrorCode.SERVICE_UNAVAILABLE);
    }
}
