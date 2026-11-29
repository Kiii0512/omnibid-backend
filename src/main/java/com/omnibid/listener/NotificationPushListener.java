package com.omnibid.listener;

import com.omnibid.event.NotificationRequested;
import com.omnibid.service.NotificationRealtimePublisher;
import com.omnibid.service.impl.NotificationPersistenceService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Slf4j
@Component
@RequiredArgsConstructor
public class NotificationPushListener {

    private final NotificationPersistenceService persistenceService;
    private final NotificationRealtimePublisher realtimePublisher;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onNotificationRequested(NotificationRequested event) {
        if (event == null || event.userId() == null) {
            return;
        }
        NotificationPersistenceService.PersistedNotification persisted;
        try {
            persisted = persistenceService.persistIfEligible(event);
        } catch (Exception ex) {
            log.warn("Lưu thông báo sau COMMIT thất bại cho userId={} type={}: {}",
                    event.userId(), event.type(), ex.getMessage(), ex);
            return;
        }

        if (persisted != null) {
            realtimePublisher.publishToUser(persisted.recipientUsername(), persisted.response());
        }
    }
}
