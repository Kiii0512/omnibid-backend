package com.omnibid.repository;

import com.omnibid.entity.SupportConversation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface SupportConversationRepository extends JpaRepository<SupportConversation, Long> {

    Optional<SupportConversation> findByUserId(Long userId);

    List<SupportConversation> findByUserIdIn(Collection<Long> userIds);

    @Query("""
        SELECT c FROM SupportConversation c
        ORDER BY COALESCE(c.lastMessageAt, c.createdAt) DESC, c.id DESC
    """)
    List<SupportConversation> findAllOrderedByActivity();
}
