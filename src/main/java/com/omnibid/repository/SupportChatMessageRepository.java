package com.omnibid.repository;

import com.omnibid.entity.SupportChatMessage;
import com.omnibid.enums.SupportChatSenderRole;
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
public interface SupportChatMessageRepository extends JpaRepository<SupportChatMessage, Long> {

    long countByConversationId(Long conversationId);

    long countByConversationIdAndSenderRoleAndReadAtIsNull(Long conversationId, SupportChatSenderRole senderRole);

    @Query("SELECT m FROM SupportChatMessage m WHERE m.conversationId = :conversationId ORDER BY m.id DESC")
    List<SupportChatMessage> findLatestByConversationId(@Param("conversationId") Long conversationId, Pageable pageable);

    @Query("SELECT m FROM SupportChatMessage m WHERE m.conversationId = :conversationId AND m.id < :beforeId ORDER BY m.id DESC")
    List<SupportChatMessage> findBeforeIdByConversationId(@Param("conversationId") Long conversationId,
                                                          @Param("beforeId") Long beforeId,
                                                          Pageable pageable);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
        UPDATE SupportChatMessage m
        SET m.readAt = :readAt
        WHERE m.conversationId = :conversationId
          AND m.senderRole = :senderRole
          AND m.readAt IS NULL
    """)
    int markUnreadAsReadBySenderRole(@Param("conversationId") Long conversationId,
                                     @Param("senderRole") SupportChatSenderRole senderRole,
                                     @Param("readAt") Instant readAt);

    @Query("""
        SELECT m.conversationId, COUNT(m.id)
        FROM SupportChatMessage m
        WHERE m.conversationId IN :conversationIds
          AND m.senderRole = :senderRole
          AND m.readAt IS NULL
        GROUP BY m.conversationId
    """)
    List<Object[]> countUnreadByConversationIdsAndSenderRole(
            @Param("conversationIds") Collection<Long> conversationIds,
            @Param("senderRole") SupportChatSenderRole senderRole
    );
}
