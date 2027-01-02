package com.omnibid.repository;

import com.omnibid.entity.ChatAttachment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

@Repository
public interface ChatAttachmentRepository extends JpaRepository<ChatAttachment, Long> {

    List<ChatAttachment> findByIdIn(Collection<Long> ids);

    List<ChatAttachment> findByOrderChatMessageIdInOrderByIdAsc(Collection<Long> messageIds);

    List<ChatAttachment> findBySupportChatMessageIdInOrderByIdAsc(Collection<Long> messageIds);

    @Query("""
        SELECT a.orderChatMessageId, COUNT(a.id)
        FROM ChatAttachment a
        WHERE a.orderChatMessageId IN :messageIds
        GROUP BY a.orderChatMessageId
    """)
    List<Object[]> countByOrderChatMessageIdIn(@Param("messageIds") Collection<Long> messageIds);

    @Query("""
        SELECT a.supportChatMessageId, COUNT(a.id)
        FROM ChatAttachment a
        WHERE a.supportChatMessageId IN :messageIds
        GROUP BY a.supportChatMessageId
    """)
    List<Object[]> countBySupportChatMessageIdIn(@Param("messageIds") Collection<Long> messageIds);
}
