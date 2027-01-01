package com.omnibid.repository;

import com.omnibid.entity.OrderChatMessage;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

@Repository
public interface OrderChatMessageRepository extends JpaRepository<OrderChatMessage, Long> {

    long countByOrderId(Long orderId);

    long countByOrderIdAndSenderIdNotAndReadAtIsNull(Long orderId, Long senderId);

    @Query("SELECT m FROM OrderChatMessage m WHERE m.orderId = :orderId ORDER BY m.id DESC")
    List<OrderChatMessage> findLatestByOrderId(@Param("orderId") Long orderId, Pageable pageable);

    @Query("SELECT m FROM OrderChatMessage m WHERE m.orderId = :orderId AND m.id < :beforeId ORDER BY m.id DESC")
    List<OrderChatMessage> findBeforeIdByOrderId(@Param("orderId") Long orderId,
                                                 @Param("beforeId") Long beforeId,
                                                 Pageable pageable);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
        UPDATE OrderChatMessage m
        SET m.readAt = :readAt
        WHERE m.orderId = :orderId
          AND m.senderId <> :readerId
          AND m.readAt IS NULL
    """)
    int markUnreadAsRead(@Param("orderId") Long orderId,
                         @Param("readerId") Long readerId,
                         @Param("readAt") Instant readAt);

    @Query("""
        SELECT m.orderId, MAX(m.id)
        FROM OrderChatMessage m
        WHERE m.orderId IN :orderIds
        GROUP BY m.orderId
    """)
    List<Object[]> findLatestMessageIdsByOrderIds(@Param("orderIds") Collection<Long> orderIds);

    @Query("""
        SELECT m.orderId, COUNT(m.id)
        FROM OrderChatMessage m
        WHERE m.orderId IN :orderIds
          AND m.senderId <> :userId
          AND m.readAt IS NULL
        GROUP BY m.orderId
    """)
    List<Object[]> countUnreadByOrderIds(@Param("orderIds") Collection<Long> orderIds,
                                         @Param("userId") Long userId);
}
