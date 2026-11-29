package com.omnibid.service;

import com.omnibid.dto.notification.NotificationResponse;

public interface NotificationRealtimePublisher {
    void publishToUser(String username, NotificationResponse notification);
}
