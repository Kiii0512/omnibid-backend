package com.omnibid.service;

import com.omnibid.enums.OrderStatus;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

public final class OrderChatPolicy {

    private static final Set<OrderStatus> OPEN_STATUSES = Collections.unmodifiableSet(
            EnumSet.of(OrderStatus.PENDING_PAYMENT, OrderStatus.PAID, OrderStatus.SHIPPING)
    );

    private OrderChatPolicy() {}

    public static Set<OrderStatus> openStatuses() {
        return OPEN_STATUSES;
    }

    public static boolean isChatOpen(OrderStatus status) {
        return status != null && OPEN_STATUSES.contains(status);
    }

    public static String closedReason(OrderStatus status) {
        if (status == null || isChatOpen(status)) {
            return null;
        }
        return status.name();
    }
}
