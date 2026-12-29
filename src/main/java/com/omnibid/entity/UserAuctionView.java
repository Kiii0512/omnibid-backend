package com.omnibid.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

@Entity
@Table(
        name = "user_auction_views",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_user_auction_views_user_auction",
                columnNames = {"user_id", "auction_id"}
        )
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class UserAuctionView {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "auction_id", nullable = false)
    private Long auctionId;

    @Column(name = "category_id", nullable = false)
    private Long categoryId;

    @Column(name = "view_count", nullable = false)
    @Builder.Default
    private int viewCount = 1;

    @Column(name = "last_viewed_at", nullable = false)
    private Instant lastViewedAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
