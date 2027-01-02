package com.omnibid.repository;

import com.omnibid.entity.Order;
import com.omnibid.enums.OrderStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface OrderRepository extends JpaRepository<Order, Long> {

    @Query(value = "SELECT * FROM orders WHERE id = :id FOR UPDATE", nativeQuery = true)
    Optional<Order> findByIdForUpdate(@Param("id") Long id);

    @Query(value = "SELECT * FROM orders WHERE id IN (:ids) ORDER BY id ASC FOR UPDATE", nativeQuery = true)
    List<Order> findAllByIdInForUpdateOrderByIdAsc(@Param("ids") List<Long> ids);

    Optional<Order> findByAuctionId(Long auctionId);

    List<Order> findByAuctionIdIn(Collection<Long> auctionIds);

    List<Order> findByBuyerId(Long buyerId);

    List<Order> findByProductId(Long productId);

    List<Order> findByProductIdAndStatusIn(Long productId, Collection<OrderStatus> statuses);

    boolean existsByProductIdAndStatusIn(Long productId, Collection<OrderStatus> statuses);

    @Query("SELECT o FROM Order o WHERE o.status = com.omnibid.enums.OrderStatus.PENDING_PAYMENT AND (o.buyerId = :userId OR o.sellerId = :userId) ORDER BY o.id ASC")
    List<Order> findUnpaidOrdersByUser(@Param("userId") Long userId);

    @Query("SELECT o FROM Order o WHERE (o.buyerId = :userId OR o.sellerId = :userId) AND (:status IS NULL OR o.status = :status)")
    Page<Order> findByBuyerOrSeller(@Param("userId") Long userId, @Param("status") OrderStatus status, Pageable pageable);

    @Query("SELECT o FROM Order o WHERE o.buyerId = :buyerId AND (:status IS NULL OR o.status = :status)")
    Page<Order> findByBuyerId(@Param("buyerId") Long buyerId, @Param("status") OrderStatus status, Pageable pageable);

    @Query("SELECT o FROM Order o WHERE o.sellerId = :sellerId AND (:status IS NULL OR o.status = :status)")
    Page<Order> findBySellerId(@Param("sellerId") Long sellerId, @Param("status") OrderStatus status, Pageable pageable);

    @Query("SELECT o FROM Order o WHERE (:status IS NULL OR o.status = :status)")
    Page<Order> findAllByStatus(@Param("status") OrderStatus status, Pageable pageable);

    @Query("SELECT o.id FROM Order o WHERE o.status = :status AND o.paymentDeadline <= :now ORDER BY o.paymentDeadline ASC, o.id ASC")
    List<Long> findIdsByStatusAndPaymentDeadlineLessThanEqual(@Param("status") OrderStatus status, @Param("now") Instant now, Pageable pageable);

    @Query("SELECT o.id FROM Order o WHERE o.status = :status AND o.confirmDeadline <= :now ORDER BY o.confirmDeadline ASC, o.id ASC")
    List<Long> findIdsByStatusAndConfirmDeadlineLessThanEqual(@Param("status") OrderStatus status, @Param("now") Instant now, Pageable pageable);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE Order o SET o.winnerEmailSentAt = :sentAt WHERE o.id = :id AND o.winnerEmailSentAt IS NULL")
    int markWinnerEmailSentIfNull(@Param("id") Long id, @Param("sentAt") Instant sentAt);

    @Query("""
        SELECT o.id FROM Order o
        WHERE o.status = com.omnibid.enums.OrderStatus.PENDING_PAYMENT
          AND o.winnerEmailSentAt IS NULL
          AND o.paymentDeadline > :now
          AND o.createdAt >= :createdAfter
        ORDER BY o.id ASC
    """)
    List<Long> findIdsPendingWinnerEmail(@Param("createdAfter") Instant createdAfter,
                                         @Param("now") Instant now,
                                         Pageable pageable);

    long countByStatus(OrderStatus status);

    @Query("SELECT o.id FROM Order o WHERE o.status = com.omnibid.enums.OrderStatus.PENDING_PAYMENT AND (o.buyerId = :userId OR o.sellerId = :userId) ORDER BY o.id ASC")
    List<Long> findUnpaidOrderIdsByUserOrderByIdAsc(@Param("userId") Long userId);

    @Query("SELECT o.id FROM Order o WHERE o.productId = :productId AND o.status IN :statuses ORDER BY o.id ASC")
    List<Long> findIdsByProductIdAndStatusInOrderByIdAsc(@Param("productId") Long productId,
                                                         @Param("statuses") Collection<OrderStatus> statuses);

    @Query("SELECT o.status, COUNT(o) FROM Order o GROUP BY o.status")
    List<Object[]> countGroupedByStatus();

    @Query("SELECT COALESCE(SUM(o.finalPrice), 0) FROM Order o WHERE o.status = com.omnibid.enums.OrderStatus.COMPLETED")
    BigDecimal sumCompletedOrderValue();

    @Query("SELECT COALESCE(SUM(o.finalPrice), 0) FROM Order o WHERE o.status = com.omnibid.enums.OrderStatus.COMPLETED AND o.completedAt >= :from AND o.completedAt <= :to")
    BigDecimal sumCompletedRevenue(@Param("from") Instant from, @Param("to") Instant to);

    @Query("""
        SELECT o FROM Order o
        WHERE (o.buyerId = :userId OR o.sellerId = :userId)
          AND (o.status IN :openStatuses
               OR EXISTS (SELECT 1 FROM OrderChatMessage m WHERE m.orderId = o.id))
    """)
    List<Order> findChatEligibleOrdersByUserId(@Param("userId") Long userId,
                                               @Param("openStatuses") Collection<OrderStatus> openStatuses);

    @Query("""
        SELECT o FROM Order o
        WHERE (:status IS NULL OR o.status = :status)
          AND (:buyerId IS NULL OR o.buyerId = :buyerId)
          AND (:sellerId IS NULL OR o.sellerId = :sellerId)
          AND (:from IS NULL OR o.createdAt >= :from)
          AND (:to IS NULL OR o.createdAt <= :to)
    """)
    Page<Order> findAdminOrders(@Param("status") OrderStatus status,
                                @Param("buyerId") Long buyerId,
                                @Param("sellerId") Long sellerId,
                                @Param("from") Instant from,
                                @Param("to") Instant to,
                                Pageable pageable);

    List<Order> findByCreatedAtGreaterThanEqualAndCreatedAtLessThan(Instant from, Instant to);

    @Query("SELECT o FROM Order o WHERE o.status = com.omnibid.enums.OrderStatus.COMPLETED AND o.completedAt >= :from AND o.completedAt < :to")
    List<Order> findCompletedInRange(@Param("from") Instant from, @Param("to") Instant to);

    @Query("""
        SELECT o FROM Order o
        WHERE (:from IS NULL OR o.createdAt >= :from)
          AND (:to IS NULL OR o.createdAt < :to)
          AND (:status IS NULL OR o.status = :status)
        ORDER BY o.createdAt DESC, o.id DESC
    """)
    List<Order> findForCsvExport(@Param("from") Instant from,
                                 @Param("to") Instant to,
                                 @Param("status") OrderStatus status,
                                 Pageable pageable);
}
