package com.omnibid.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;

@Entity
@Table(name = "user_email_preferences")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class UserEmailPreference {

    @Id
    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "leader_ending_soon_email", nullable = false)
    @Builder.Default
    private boolean leaderEndingSoonEmail = true;

    @Column(name = "watchlist_opening_soon_email", nullable = false)
    @Builder.Default
    private boolean watchlistOpeningSoonEmail = true;

    @Column(name = "new_review_email", nullable = false)
    @Builder.Default
    private boolean newReviewEmail = true;

    @Column(name = "saved_search_email", nullable = false)
    @Builder.Default
    private boolean savedSearchEmail = false;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
