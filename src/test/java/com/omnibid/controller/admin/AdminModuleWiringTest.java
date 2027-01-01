package com.omnibid.controller.admin;

import com.omnibid.config.AppProperties;
import com.omnibid.repository.AuctionRepository;
import com.omnibid.repository.CategoryRepository;
import com.omnibid.repository.OrderRepository;
import com.omnibid.repository.PaymentRepository;
import com.omnibid.repository.ProductImageRepository;
import com.omnibid.repository.ProductRepository;
import com.omnibid.repository.ReportRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.repository.UserStrikeRepository;
import com.omnibid.security.RefreshTokenService;
import com.omnibid.service.CategoryService;
import com.omnibid.service.NotificationService;
import com.omnibid.service.OrderChatWebSocketPublisher;
import com.omnibid.service.ReportService;
import com.omnibid.service.UserStrikeService;
import com.omnibid.service.WebSocketPublisher;
import com.omnibid.service.admin.AdminAuctionService;
import com.omnibid.service.admin.AdminOrderService;
import com.omnibid.service.admin.AdminProductService;
import com.omnibid.service.admin.AdminStatisticsService;
import com.omnibid.service.admin.AdminUserService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.access.prepost.PreAuthorize;

import java.time.Clock;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AdminModuleWiringTest {

    @Configuration
    @ComponentScan(basePackages = {
            "com.omnibid.controller.admin",
            "com.omnibid.service.admin.impl"
    })
    static class TestAdminWiringConfig {
        @Bean ProductRepository productRepository() { return Mockito.mock(ProductRepository.class); }
        @Bean ProductImageRepository productImageRepository() { return Mockito.mock(ProductImageRepository.class); }
        @Bean OrderRepository orderRepository() { return Mockito.mock(OrderRepository.class); }
        @Bean PaymentRepository paymentRepository() { return Mockito.mock(PaymentRepository.class); }
        @Bean AuctionRepository auctionRepository() { return Mockito.mock(AuctionRepository.class); }
        @Bean UserRepository userRepository() { return Mockito.mock(UserRepository.class); }
        @Bean UserStrikeRepository userStrikeRepository() { return Mockito.mock(UserStrikeRepository.class); }
        @Bean ReportRepository reportRepository() { return Mockito.mock(ReportRepository.class); }
        @Bean CategoryRepository categoryRepository() { return Mockito.mock(CategoryRepository.class); }
        @Bean NotificationService notificationService() { return Mockito.mock(NotificationService.class); }
        @Bean WebSocketPublisher webSocketPublisher() { return Mockito.mock(WebSocketPublisher.class); }
        @Bean OrderChatWebSocketPublisher orderChatWebSocketPublisher() { return Mockito.mock(OrderChatWebSocketPublisher.class); }
        @Bean RefreshTokenService refreshTokenService() { return Mockito.mock(RefreshTokenService.class); }
        @Bean CategoryService categoryService() { return Mockito.mock(CategoryService.class); }
        @Bean ReportService reportService() { return Mockito.mock(ReportService.class); }
        @Bean UserStrikeService userStrikeService() { return Mockito.mock(UserStrikeService.class); }
        @Bean AppProperties appProperties() { return new AppProperties(); }
        @Bean Clock clock() { return Clock.systemUTC(); }
    }

    @Test
    @DisplayName("Component scanning & Spring DI wires all 7 Admin controllers and 5 Admin services cleanly")
    void adminControllersAndServicesAreScannedAndWired() {
        try (AnnotationConfigApplicationContext ctx = new AnnotationConfigApplicationContext(TestAdminWiringConfig.class)) {
            List<Class<?>> controllerClasses = List.of(
                    AdminUserController.class,
                    AdminProductController.class,
                    AdminAuctionController.class,
                    AdminOrderController.class,
                    AdminCategoryController.class,
                    AdminReportController.class,
                    AdminStatisticsController.class
            );

            for (Class<?> controllerClass : controllerClasses) {
                Object bean = ctx.getBean(controllerClass);
                assertThat(bean).isNotNull();
                PreAuthorize preAuthorize = controllerClass.getAnnotation(PreAuthorize.class);
                assertThat(preAuthorize).isNotNull();
                assertThat(preAuthorize.value()).isEqualTo("hasRole('ADMIN')");
            }

            assertThat(ctx.getBean(AdminUserService.class)).isNotNull();
            assertThat(ctx.getBean(AdminProductService.class)).isNotNull();
            assertThat(ctx.getBean(AdminAuctionService.class)).isNotNull();
            assertThat(ctx.getBean(AdminOrderService.class)).isNotNull();
            assertThat(ctx.getBean(AdminStatisticsService.class)).isNotNull();
        }
    }
}
