package com.omnibid.it;

import com.omnibid.entity.Order;
import com.omnibid.entity.User;
import com.omnibid.enums.NotificationType;
import com.omnibid.enums.UserRole;
import com.omnibid.enums.UserStatus;
import com.omnibid.repository.UserRepository;
import com.omnibid.security.JwtTokenProvider;
import com.omnibid.service.NotificationService;
import com.omnibid.support.BaseIT;
import com.omnibid.support.Seed;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.Key;
import java.time.Duration;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpHeaders;

import static org.assertj.core.api.Assertions.assertThat;

public class AuthorizationIT extends BaseIT {

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private NotificationService notificationService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Value("${jwt.secret}")
    private String jwtSecret;

    @Test
    @DisplayName("INT-AUT-01 Không token / token sai / token hết hạn gọi GET /orders -> 401 UNAUTHORIZED")
    void testUnauthenticatedRequests() {
        ResponseEntity<String> noTokenRes = api.anonymous().get("/orders");
        assertThat(noTokenRes.getStatusCode().value()).isEqualTo(401);
        assertThat(noTokenRes.getBody()).contains("UNAUTHORIZED");

        ResponseEntity<String> badTokenRes = api.asToken("invalid.bearer.token").get("/orders");
        assertThat(badTokenRes.getStatusCode().value()).isEqualTo(401);
        assertThat(badTokenRes.getBody()).contains("UNAUTHORIZED");

        Key key = Keys.hmacShaKeyFor(jwtSecret.getBytes(StandardCharsets.UTF_8));
        Date now = Date.from(mutableClock.instant());
        Date past = new Date(now.getTime() - 3600_000);
        String expiredToken = Jwts.builder()
                .setSubject(String.valueOf(buyer.getId()))
                .claim("role", "USER")
                .claim("ver", buyer.getTokenVersion())
                .setIssuedAt(new Date(now.getTime() - 7200_000))
                .setExpiration(past)
                .signWith(key, SignatureAlgorithm.HS256)
                .compact();

        ResponseEntity<String> expiredRes = api.asToken(expiredToken).get("/orders");
        assertThat(expiredRes.getStatusCode().value()).isEqualTo(401);
        assertThat(expiredRes.getBody()).contains("UNAUTHORIZED");
    }

    @Test
    @DisplayName("INT-AUT-01b Đăng xuất mọi thiết bị (/auth/logout-all) và đổi mật khẩu vô hiệu hóa JWT cũ (401 UNAUTHORIZED)")
    void testLogoutAndChangePasswordInvalidateOldToken() {
        String token1 = jwtTokenProvider.generateToken(buyer.getId(), buyer.getRole(), buyer.getTokenVersion());
        assertThat(api.asToken(token1).get("/users/me").getStatusCode().value()).isEqualTo(200);

        // Đăng xuất mọi thiết bị -> token1 thành 401
        ResponseEntity<String> logoutRes = api.asToken(token1).post("/auth/logout-all", null);
        assertThat(logoutRes.getStatusCode().value()).isEqualTo(200);
        assertThat(api.asToken(token1).get("/users/me").getStatusCode().value()).isEqualTo(401);

        // Đăng nhập lại để lấy token mới
        ResponseEntity<String> loginRes = api.anonymous().post("/auth/login", Map.of(
                "email", buyer.getEmail(),
                "password", Seed.DEFAULT_PASSWORD
        ));
        assertThat(loginRes.getStatusCode().value()).isEqualTo(200);
        String token2 = jsonMapper.readTree(loginRes.getBody()).path("data").path("accessToken").asText();

        // Đổi mật khẩu -> token2 thành 401
        ResponseEntity<String> changePwRes = api.asToken(token2).patch("/users/me/password", Map.of(
                "currentPassword", Seed.DEFAULT_PASSWORD,
                "newPassword", "NewPassword456",
                "confirmPassword", "NewPassword456"
        ));
        assertThat(changePwRes.getStatusCode().value()).isEqualTo(200);
        assertThat(api.asToken(token2).get("/users/me").getStatusCode().value()).isEqualTo(401);
    }

    @Test
    @DisplayName("INT-AUT-01c 5 lần đăng nhập sai -> lần 6 trả 429 kể cả đúng mật khẩu; sau 15 phút đăng nhập lại được")
    void testLoginRateLimitAndRecoveryAfter15Minutes() {
        for (int i = 0; i < 5; i++) {
            ResponseEntity<String> fail = api.anonymous().post("/auth/login", Map.of(
                    "email", buyer.getEmail(),
                    "password", "WrongPass123"
            ));
            assertThat(fail.getStatusCode().value()).isEqualTo(401);
        }

        // Lần 6 kể cả đúng mật khẩu -> 429
        ResponseEntity<String> blocked = api.anonymous().post("/auth/login", Map.of(
                "email", buyer.getEmail(),
                "password", Seed.DEFAULT_PASSWORD
        ));
        assertThat(blocked.getStatusCode().value()).isEqualTo(429);
        assertThat(blocked.getBody()).contains("TOO_MANY_REQUESTS");

        // Sau 15 phút -> đăng nhập thành công
        mutableClock.advance(Duration.ofMinutes(15).plusSeconds(1));
        ResponseEntity<String> ok = api.anonymous().post("/auth/login", Map.of(
                "email", buyer.getEmail(),
                "password", Seed.DEFAULT_PASSWORD
        ));
        assertThat(ok.getStatusCode().value()).isEqualTo(200);
    }

    @Test
    @DisplayName("INT-AUT-01d Refresh token HttpOnly cookie: login -> rotate -> reuse detection -> expired -> logout -> CSRF")
    void testRefreshTokenCookieRotationReuseLogoutAndCsrf() {
        // 1. Login sets HttpOnly cookie and does NOT expose refreshToken in body
        ResponseEntity<String> loginRes = api.anonymous().post("/auth/login", Map.of(
                "email", buyer.getEmail(),
                "password", Seed.DEFAULT_PASSWORD
        ));
        assertThat(loginRes.getStatusCode().value()).isEqualTo(200);
        assertThat(loginRes.getBody()).doesNotContain("refreshToken");

        String setCookie1 = loginRes.getHeaders().getFirst(HttpHeaders.SET_COOKIE);
        assertThat(setCookie1).isNotNull();
        assertThat(setCookie1).contains("omnibid_refresh_token=");
        assertThat(setCookie1).contains("HttpOnly");
        assertThat(setCookie1).contains("Path=/api/v1/auth");
        assertThat(setCookie1).contains("SameSite=Lax");
        String cookiePair1 = setCookie1.split(";", 2)[0];

        // 2. Cross-origin CSRF attempts on /auth/refresh -> 403 (blocked by CorsFilter on Origin and validateOrigin on Referer)
        ResponseEntity<String> csrfOriginRes = api.anonymous().post("/auth/refresh", null, Map.of(
                HttpHeaders.COOKIE, cookiePair1,
                HttpHeaders.ORIGIN, "https://evil.example"
        ));
        assertThat(csrfOriginRes.getStatusCode().value()).isEqualTo(403);

        ResponseEntity<String> csrfRefererRes = api.anonymous().post("/auth/refresh", null, Map.of(
                HttpHeaders.COOKIE, cookiePair1,
                HttpHeaders.REFERER, "https://evil.example/steal"
        ));
        assertThat(csrfRefererRes.getStatusCode().value()).isEqualTo(403);
        assertThat(csrfRefererRes.getBody()).contains("FORBIDDEN");

        // 3. Valid refresh rotates cookie and returns new accessToken
        ResponseEntity<String> refreshRes = api.anonymous().post("/auth/refresh", null, Map.of(
                HttpHeaders.COOKIE, cookiePair1,
                HttpHeaders.ORIGIN, "http://localhost:3000"
        ));
        assertThat(refreshRes.getStatusCode().value()).isEqualTo(200);
        assertThat(refreshRes.getBody()).doesNotContain("refreshToken");
        String newAccessToken = jsonMapper.readTree(refreshRes.getBody()).path("data").path("accessToken").asText();
        assertThat(newAccessToken).isNotBlank();
        assertThat(api.asToken(newAccessToken).get("/users/me").getStatusCode().value()).isEqualTo(200);

        String setCookie2 = refreshRes.getHeaders().getFirst(HttpHeaders.SET_COOKIE);
        assertThat(setCookie2).isNotNull().contains("HttpOnly");
        String cookiePair2 = setCookie2.split(";", 2)[0];
        assertThat(cookiePair2).isNotEqualTo(cookiePair1);

        // 4. Reusing old cookiePair1 -> 401 AND revokes entire family (so cookiePair2 also fails!)
        ResponseEntity<String> reuseRes = api.anonymous().post("/auth/refresh", null, Map.of(
                HttpHeaders.COOKIE, cookiePair1
        ));
        assertThat(reuseRes.getStatusCode().value()).isEqualTo(401);

        ResponseEntity<String> familyRevokedRes = api.anonymous().post("/auth/refresh", null, Map.of(
                HttpHeaders.COOKIE, cookiePair2
        ));
        assertThat(familyRevokedRes.getStatusCode().value()).isEqualTo(401);

        // 5. Login again, then logout revokes current device refresh token and clears cookie
        ResponseEntity<String> loginRes2 = api.anonymous().post("/auth/login", Map.of(
                "email", buyer.getEmail(),
                "password", Seed.DEFAULT_PASSWORD
        ));
        String accessToken2 = jsonMapper.readTree(loginRes2.getBody()).path("data").path("accessToken").asText();
        String cookiePair3 = loginRes2.getHeaders().getFirst(HttpHeaders.SET_COOKIE).split(";", 2)[0];

        ResponseEntity<String> logoutRes = api.asToken(accessToken2).post("/auth/logout", null, Map.of(
                HttpHeaders.COOKIE, cookiePair3
        ));
        assertThat(logoutRes.getStatusCode().value()).isEqualTo(200);
        List<String> logoutCookies = logoutRes.getHeaders().get(HttpHeaders.SET_COOKIE);
        assertThat(logoutCookies).isNotNull();
        assertThat(logoutCookies.get(0)).contains("Max-Age=0");

        ResponseEntity<String> afterLogoutRefresh = api.anonymous().post("/auth/refresh", null, Map.of(
                HttpHeaders.COOKIE, cookiePair3
        ));
        assertThat(afterLogoutRefresh.getStatusCode().value()).isEqualTo(401);

        // 6. Expired refresh token -> 401
        ResponseEntity<String> loginRes3 = api.anonymous().post("/auth/login", Map.of(
                "email", buyer.getEmail(),
                "password", Seed.DEFAULT_PASSWORD
        ));
        String cookiePair4 = loginRes3.getHeaders().getFirst(HttpHeaders.SET_COOKIE).split(";", 2)[0];
        mutableClock.advance(Duration.ofDays(8));

        ResponseEntity<String> expiredRefresh = api.anonymous().post("/auth/refresh", null, Map.of(
                HttpHeaders.COOKIE, cookiePair4
        ));
        assertThat(expiredRefresh.getStatusCode().value()).isEqualTo(401);
    }

    @Test
    @DisplayName("INT-AUT-01e Tách /auth/logout (1 thiết bị, idempotent) và /auth/logout-all (mọi thiết bị, bắt buộc auth)")
    void testSingleDeviceLogoutAndLogoutAll() {
        // 1. Thiết bị A và thiết bị B cùng đăng nhập -> 2 family_id khác nhau
        ResponseEntity<String> loginA = api.anonymous().post("/auth/login", Map.of(
                "email", buyer.getEmail(),
                "password", Seed.DEFAULT_PASSWORD
        ));
        ResponseEntity<String> loginB = api.anonymous().post("/auth/login", Map.of(
                "email", buyer.getEmail(),
                "password", Seed.DEFAULT_PASSWORD
        ));
        assertThat(loginA.getStatusCode().value()).isEqualTo(200);
        assertThat(loginB.getStatusCode().value()).isEqualTo(200);

        String cookieA = loginA.getHeaders().getFirst(HttpHeaders.SET_COOKIE).split(";", 2)[0];
        String cookieB = loginB.getHeaders().getFirst(HttpHeaders.SET_COOKIE).split(";", 2)[0];
        String accessTokenB = jsonMapper.readTree(loginB.getBody()).path("data").path("accessToken").asText();
        int tokenVersionBefore = userRepository.findById(buyer.getId()).orElseThrow().getTokenVersion();

        // 2. Thiết bị A gọi POST /auth/logout không cần Bearer token (kể cả khi access token hết hạn)
        ResponseEntity<String> logoutA = api.anonymous().post("/auth/logout", null, Map.of(
                HttpHeaders.COOKIE, cookieA
        ));
        assertThat(logoutA.getStatusCode().value()).isEqualTo(200);
        assertThat(logoutA.getHeaders().getFirst(HttpHeaders.SET_COOKIE)).contains("Max-Age=0");
        assertThat(userRepository.findById(buyer.getId()).orElseThrow().getTokenVersion()).isEqualTo(tokenVersionBefore);

        // Thiết bị A không thể refresh nữa, nhưng thiết bị B vẫn refresh thành công
        assertThat(api.anonymous().post("/auth/refresh", null, Map.of(HttpHeaders.COOKIE, cookieA)).getStatusCode().value())
                .isEqualTo(401);
        ResponseEntity<String> refreshB = api.anonymous().post("/auth/refresh", null, Map.of(HttpHeaders.COOKIE, cookieB));
        assertThat(refreshB.getStatusCode().value()).isEqualTo(200);
        String cookieBRotated = refreshB.getHeaders().getFirst(HttpHeaders.SET_COOKIE).split(";", 2)[0];

        // 3. /auth/logout idempotent khi thiếu cookie, token lạ hoặc token đã thu hồi
        ResponseEntity<String> logoutNoCookie = api.anonymous().post("/auth/logout", null);
        assertThat(logoutNoCookie.getStatusCode().value()).isEqualTo(200);
        assertThat(logoutNoCookie.getHeaders().getFirst(HttpHeaders.SET_COOKIE)).contains("Max-Age=0");

        ResponseEntity<String> logoutUnknown = api.anonymous().post("/auth/logout", null, Map.of(
                HttpHeaders.COOKIE, "omnibid_refresh_token=nonexistent-token-value"
        ));
        assertThat(logoutUnknown.getStatusCode().value()).isEqualTo(200);
        assertThat(logoutUnknown.getHeaders().getFirst(HttpHeaders.SET_COOKIE)).contains("Max-Age=0");

        ResponseEntity<String> logoutAlreadyRevoked = api.anonymous().post("/auth/logout", null, Map.of(
                HttpHeaders.COOKIE, cookieA
        ));
        assertThat(logoutAlreadyRevoked.getStatusCode().value()).isEqualTo(200);
        assertThat(logoutAlreadyRevoked.getHeaders().getFirst(HttpHeaders.SET_COOKIE)).contains("Max-Age=0");

        // 4. /auth/logout-all khi chưa đăng nhập -> 401
        assertThat(api.anonymous().post("/auth/logout-all", null).getStatusCode().value()).isEqualTo(401);

        // 5. /auth/logout-all khi đã đăng nhập -> tăng token_version, thu hồi cả thiết bị B và thiết bị C mới đăng nhập
        ResponseEntity<String> loginC = api.anonymous().post("/auth/login", Map.of(
                "email", buyer.getEmail(),
                "password", Seed.DEFAULT_PASSWORD
        ));
        String cookieC = loginC.getHeaders().getFirst(HttpHeaders.SET_COOKIE).split(";", 2)[0];

        ResponseEntity<String> logoutAllRes = api.asToken(accessTokenB).post("/auth/logout-all", null);
        assertThat(logoutAllRes.getStatusCode().value()).isEqualTo(200);
        assertThat(logoutAllRes.getHeaders().getFirst(HttpHeaders.SET_COOKIE)).contains("Max-Age=0");
        assertThat(userRepository.findById(buyer.getId()).orElseThrow().getTokenVersion()).isEqualTo(tokenVersionBefore + 1);
        assertThat(api.asToken(accessTokenB).get("/users/me").getStatusCode().value()).isEqualTo(401);
        assertThat(api.anonymous().post("/auth/refresh", null, Map.of(HttpHeaders.COOKIE, cookieBRotated)).getStatusCode().value())
                .isEqualTo(401);
        assertThat(api.anonymous().post("/auth/refresh", null, Map.of(HttpHeaders.COOKIE, cookieC)).getStatusCode().value())
                .isEqualTo(401);
    }

    @Test
    @DisplayName("INT-AUT-02 GET /orders/{id} bởi BUYER, SELLER (200), ADMIN (403), OTHER (403)")
    void testOrderAccessPermissions() {
        Order order = seed.orderPaid(buyer, seller);

        assertThat(api.as(buyer).get("/orders/" + order.getId()).getStatusCode().value()).isEqualTo(200);
        assertThat(api.as(seller).get("/orders/" + order.getId()).getStatusCode().value()).isEqualTo(200);
        assertThat(api.as(admin).get("/orders/" + order.getId()).getStatusCode().value()).isEqualTo(403);
        assertThat(api.as(other).get("/orders/" + order.getId()).getStatusCode().value()).isEqualTo(403);
        // Admin xem qua /admin/orders/{id} -> 200
        assertThat(api.as(admin).get("/admin/orders/" + order.getId()).getStatusCode().value()).isEqualTo(200);
    }

    @Test
    @DisplayName("INT-AUT-03 GET /orders của OTHER không thấy đơn người khác")
    void testListOrdersIsolation() {
        seed.orderPendingPayment(buyer, seller);

        ResponseEntity<String> res = api.as(other).get("/orders");
        assertThat(res.getStatusCode().value()).isEqualTo(200);

        JsonNode content = jsonMapper.readTree(res.getBody()).path("data").path("content");
        assertThat(content.isArray()).isTrue();
        assertThat(content.size()).isEqualTo(0);
    }

    @Test
    @DisplayName("INT-AUT-04 POST/GET /orders/{id}/payments bởi SELLER, ADMIN, OTHER -> 403")
    void testPaymentAccessPermissions() {
        Order order = seed.orderPendingPayment(buyer, seller);
        Map<String, Object> body = Map.of("method", "MOCK_CARD");
        Map<String, String> headers = Map.of("Idempotency-Key", UUID.randomUUID().toString());

        assertThat(api.as(seller).post("/orders/" + order.getId() + "/payments", body, headers).getStatusCode().value()).isEqualTo(403);
        assertThat(api.as(admin).post("/orders/" + order.getId() + "/payments", body, headers).getStatusCode().value()).isEqualTo(403);
        assertThat(api.as(other).post("/orders/" + order.getId() + "/payments", body, headers).getStatusCode().value()).isEqualTo(403);
        assertThat(api.as(seller).get("/orders/" + order.getId() + "/payments").getStatusCode().value()).isEqualTo(403);
    }

    @Test
    @DisplayName("INT-AUT-05 User BANNED với token còn hạn -> 403 ACCOUNT_BANNED ở cả endpoint bảo vệ và Public")
    void testBannedUserBlockedEverywhere() {
        User bannedUser = seed.createUser("banned-user@omnibid.com", "Banned Guy", UserRole.USER, UserStatus.ACTIVE);
        String token = jwtTokenProvider.generateToken(bannedUser.getId(), UserRole.USER, bannedUser.getTokenVersion());

        bannedUser.setStatus(UserStatus.BANNED);
        userRepository.save(bannedUser);

        // Endpoint bảo vệ
        ResponseEntity<String> protectedRes = api.asToken(token).get("/orders");
        assertThat(protectedRes.getStatusCode().value()).isEqualTo(403);
        assertThat(protectedRes.getBody()).contains("ACCOUNT_BANNED");

        // Endpoint Public
        ResponseEntity<String> publicRes = api.asToken(token).get("/auctions");
        assertThat(publicRes.getStatusCode().value()).isEqualTo(403);
        assertThat(publicRes.getBody()).contains("ACCOUNT_BANNED");
    }

    @Test
    @DisplayName("INT-AUT-06 USER gọi các endpoint admin -> 403 FORBIDDEN")
    void testAdminEndpointsProtected() {
        assertThat(api.as(buyer).get("/admin/users").getStatusCode().value()).isEqualTo(403);
        assertThat(api.as(buyer).get("/admin/statistics").getStatusCode().value()).isEqualTo(403);
        assertThat(api.as(buyer).post("/admin/reports/1/resolve", Map.of("decision", "REJECTED", "note", "x")).getStatusCode().value()).isEqualTo(403);
    }

    @Test
    @DisplayName("INT-AUT-08 OTHER POST /notifications/{id}/read thông báo của BUYER -> 403 FORBIDDEN, không đổi is_read")
    void testNotificationReadPermissions() {
        new TransactionTemplate(transactionManager).executeWithoutResult(status ->
                notificationService.notify(buyer.getId(), NotificationType.ORDER_UPDATE, "Test Title", "Test Content", "ORDER", 999L)
        );
        Long notifId = jdbcTemplate.queryForObject(
                "SELECT id FROM notifications WHERE user_id = ? ORDER BY id DESC LIMIT 1",
                Long.class, buyer.getId()
        );

        ResponseEntity<String> res = api.as(other).post("/notifications/" + notifId + "/read", null);
        assertThat(res.getStatusCode().value()).isEqualTo(403);

        Boolean isRead = jdbcTemplate.queryForObject(
                "SELECT is_read FROM notifications WHERE id = ?", Boolean.class, notifId
        );
        assertThat(isRead).isFalse();
    }

    @Test
    @DisplayName("INT-AUT-10 Preflight CORS từ origin Frontend với header Authorization, Idempotency-Key")
    void testCorsPreflight() {
        Map<String, String> headers = Map.of(
                "Origin", "http://localhost:3000",
                "Access-Control-Request-Method", "POST",
                "Access-Control-Request-Headers", "authorization,idempotency-key"
        );

        ResponseEntity<String> res = api.anonymous().options("/orders/1/payments", headers);
        assertThat(res.getStatusCode().is2xxSuccessful()).isTrue();
        assertThat(res.getHeaders().getAccessControlAllowOrigin()).isEqualTo("http://localhost:3000");

        ResponseEntity<String> corsGetRes = api.anonymous().get("/categories", Map.of(
                "Origin", "http://localhost:3000"
        ));
        assertThat(corsGetRes.getStatusCode().is2xxSuccessful()).isTrue();
        assertThat(corsGetRes.getHeaders().getAccessControlAllowOrigin()).isEqualTo("http://localhost:3000");
        assertThat(corsGetRes.getHeaders().getAccessControlExposeHeaders())
                .contains("Retry-After", "Date");
    }
}
