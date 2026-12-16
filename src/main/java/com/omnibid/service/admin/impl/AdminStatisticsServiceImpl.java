package com.omnibid.service.admin.impl;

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
import com.omnibid.service.admin.AdminStatisticsService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class AdminStatisticsServiceImpl implements AdminStatisticsService {

    private final UserRepository userRepository;
    private final AuctionRepository auctionRepository;
    private final OrderRepository orderRepository;
    private final ReportRepository reportRepository;

    @Override
    @Transactional(readOnly = true)
    public AdminStatisticsResponse getStatistics(CurrentUser admin) {
        AdminServiceSupport.requireAdmin(admin);

        long totalUsers = userRepository.count();
        long bannedUsers = userRepository.countByStatus(UserStatus.BANNED);

        Map<AuctionStatus, Long> auctionsByStatus = new LinkedHashMap<>();
        for (AuctionStatus st : AuctionStatus.values()) {
            auctionsByStatus.put(st, 0L);
        }
        for (Object[] row : auctionRepository.countGroupedByStatus()) {
            auctionsByStatus.put((AuctionStatus) row[0], ((Number) row[1]).longValue());
        }

        Map<OrderStatus, Long> ordersByStatus = new LinkedHashMap<>();
        for (OrderStatus st : OrderStatus.values()) {
            ordersByStatus.put(st, 0L);
        }
        for (Object[] row : orderRepository.countGroupedByStatus()) {
            ordersByStatus.put((OrderStatus) row[0], ((Number) row[1]).longValue());
        }

        BigDecimal completedValue = orderRepository.sumCompletedOrderValue();
        BigDecimal completedOrderValue = completedValue != null
                ? completedValue.setScale(0, RoundingMode.UNNECESSARY)
                : BigDecimal.ZERO;

        long pendingReports = reportRepository.countByStatus(ReportStatus.PENDING);

        return new AdminStatisticsResponse(
                totalUsers,
                bannedUsers,
                auctionsByStatus,
                ordersByStatus,
                completedOrderValue,
                pendingReports
        );
    }
}
