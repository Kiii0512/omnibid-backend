package com.omnibid.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Springdoc OpenAPI metadata.
 * <ul>
 *     <li>Swagger UI: {@code /swagger-ui/index.html}</li>
 *     <li>OpenAPI JSON: {@code /v3/api-docs}</li>
 * </ul>
 * Protected endpoints use {@code Authorization: Bearer <accessToken>}. The refresh token is never
 * exposed to JavaScript: it travels only in the HttpOnly cookie set by {@code /api/v1/auth/login}
 * and {@code /api/v1/auth/refresh}.
 */
@Configuration
public class OpenApiConfig {

    public static final String BEARER_SCHEME = "bearerAuth";

    @Bean
    public OpenAPI omnibidOpenApi(@Value("${app.api-docs.version:v1}") String version) {
        return new OpenAPI()
                .info(new Info()
                        .title("Omnibid Backend API")
                        .version(version)
                        .description("""
                                REST API của sàn đấu giá Omnibid (Spring Boot, chuẩn v4).

                                **Xác thực**
                                1. `POST /api/v1/auth/login` trả `accessToken` (JWT ngắn hạn) trong body và đặt
                                   refresh token vào cookie HttpOnly.
                                2. Gọi API được bảo vệ với header `Authorization: Bearer <accessToken>`.
                                3. Khi nhận 401, gọi `POST /api/v1/auth/refresh` (trình duyệt tự gửi cookie,
                                   kèm header `X-Requested-With: XMLHttpRequest`) để nhận access token mới.

                                **Realtime**: STOMP qua WebSocket `/ws`, kênh cá nhân `/user/queue/notifications`,
                                kênh phiên `/topic/auctions/{id}`.

                                Mọi response có dạng `{ "success": true, "data": ... }` hoặc
                                `{ "success": false, "error": { "code", "message", "details" } }`.
                                """))
                .components(new Components()
                        .addSecuritySchemes(BEARER_SCHEME, new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT")
                                .description("Access token nhận từ /api/v1/auth/login hoặc /api/v1/auth/refresh")))
                .addSecurityItem(new SecurityRequirement().addList(BEARER_SCHEME));
    }
}
