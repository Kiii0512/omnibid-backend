package com.omnibid.service.admin;

import com.omnibid.common.PageResponse;
import com.omnibid.dto.admin.AdminCancelOrderRequest;
import com.omnibid.dto.admin.AdminOrderDetailResponse;
import com.omnibid.dto.order.OrderSummaryResponse;
import com.omnibid.enums.OrderStatus;
import com.omnibid.security.CurrentUser;
import org.springframework.data.domain.Pageable;

import java.time.Instant;

public interface AdminOrderService {

    PageResponse<OrderSummaryResponse> getOrders(CurrentUser admin, OrderStatus status, Long buyerId, Long sellerId, Instant fromDate, Instant toDate, Pageable pageable);

    AdminOrderDetailResponse getOrderById(CurrentUser admin, Long orderId);

    AdminOrderDetailResponse cancelOrder(CurrentUser admin, Long orderId, AdminCancelOrderRequest request);
}
