package com.omnibid.service.admin;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.dto.admin.AdminStatisticsResponse;
import com.omnibid.enums.AuctionStatus;
import com.omnibid.enums.OrderStatus;
import com.omnibid.enums.ReportStatus;
import com.omnibid.enums.UserStatus;
import com.omnibid.repository.AuctionRepository;
import com.omnibid.repository.OrderRepository;
import com.omnibid.repository.ReportRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.security.CurrentUser;
import com.omnibid.service.admin.impl.AdminStatisticsServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminStatisticsServiceTest {

    private final CurrentUser adminUser = new CurrentUser(9L, true);
    private final CurrentUser regularUser = new CurrentUser(3L, false);

    @Mock
    private UserRepository userRepository;
    @Mock
    private AuctionRepository auctionRepository;
    @Mock
    private OrderRepository orderRepository;
    @Mock
    private ReportRepository reportRepository;

    private AdminStatisticsServiceImpl adminStatisticsService;

    @BeforeEach
    void setUp() {
        adminStatisticsService = new AdminStatisticsServiceImpl(
                userRepository,
                auctionRepository,
                orderRepository,
                reportRepository
        );
    }

    @Test
    @DisplayName("getStatistics: returns cumulative stats with all status keys initialized to 0")
    void getStatistics_ReturnsAllKeys() {
        when(userRepository.count()).thenReturn(25L);
        when(userRepository.countByStatus(UserStatus.BANNED)).thenReturn(2L);
        when(auctionRepository.countGroupedByStatus()).thenReturn(List.of(
                new Object[]{AuctionStatus.ACTIVE, 5L},
                new Object[]{AuctionStatus.ENDED, 10L}
        ));
        when(orderRepository.countGroupedByStatus()).thenReturn(List.<Object[]>of(
                new Object[]{OrderStatus.COMPLETED, 8L}
        ));
        when(orderRepository.sumCompletedOrderValue()).thenReturn(BigDecimal.valueOf(15000000));
        when(reportRepository.countByStatus(ReportStatus.PENDING)).thenReturn(3L);

        AdminStatisticsResponse res = adminStatisticsService.getStatistics(adminUser);

        assertThat(res.totalUsers()).isEqualTo(25L);
        assertThat(res.bannedUsers()).isEqualTo(2L);
        assertThat(res.auctionsByStatus()).containsOnlyKeys(AuctionStatus.values());
        assertThat(res.auctionsByStatus().get(AuctionStatus.ACTIVE)).isEqualTo(5L);
        assertThat(res.auctionsByStatus().get(AuctionStatus.SCHEDULED)).isEqualTo(0L);
        assertThat(res.ordersByStatus()).containsOnlyKeys(OrderStatus.values());
        assertThat(res.ordersByStatus().get(OrderStatus.COMPLETED)).isEqualTo(8L);
        assertThat(res.ordersByStatus().get(OrderStatus.PENDING_PAYMENT)).isEqualTo(0L);
        assertThat(res.completedOrderValue()).isEqualByComparingTo(BigDecimal.valueOf(15000000));
        assertThat(res.pendingReports()).isEqualTo(3L);
    }

    @Test
    @DisplayName("Non-admin caller gets FORBIDDEN")
    void nonAdminCaller_ThrowsForbidden() {
        assertThatThrownBy(() -> adminStatisticsService.getStatistics(regularUser))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getCode())
                .isEqualTo(ErrorCode.FORBIDDEN);
    }
}
