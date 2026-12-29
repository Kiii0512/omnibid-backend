package com.omnibid.entity;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.enums.ProductCondition;
import com.omnibid.enums.ProductStatus;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;

@Entity
@Table(name = "products")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Product {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "seller_id", nullable = false)
    private Long sellerId;

    @Column(name = "category_id", nullable = false)
    private Long categoryId;

    @Column(name = "custom_category_name", length = 100)
    private String customCategoryName;

    @Column(nullable = false)
    private String title;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(name = "item_condition", nullable = false)
    private ProductCondition condition;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    @Builder.Default
    private ProductStatus status = ProductStatus.AVAILABLE;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private Instant updatedAt;

    public void markInAuction() {
        require(this.status == ProductStatus.AVAILABLE, "markInAuction");
        this.status = ProductStatus.IN_AUCTION;
    }

    public void reserve() {
        if (this.status == ProductStatus.HIDDEN) {
            return;
        }
        require(this.status == ProductStatus.IN_AUCTION, "reserve");
        this.status = ProductStatus.RESERVED;
    }

    public void release() {
        if (this.status == ProductStatus.HIDDEN) {
            return;
        }
        require(this.status == ProductStatus.IN_AUCTION || this.status == ProductStatus.RESERVED, "release");
        this.status = ProductStatus.AVAILABLE;
    }

    public void markSold() {
        if (this.status == ProductStatus.HIDDEN) {
            return;
        }
        require(this.status == ProductStatus.RESERVED, "markSold");
        this.status = ProductStatus.SOLD;
    }

    public void hide() {
        require(
                this.status == ProductStatus.AVAILABLE
                        || this.status == ProductStatus.IN_AUCTION
                        || this.status == ProductStatus.RESERVED,
                "hide"
        );
        this.status = ProductStatus.HIDDEN;
    }

    public boolean isEditable() {
        return this.status == ProductStatus.AVAILABLE;
    }

    private void require(boolean condition, String operation) {
        if (!condition) {
            throw new BusinessException(
                    ErrorCode.INVALID_STATUS_TRANSITION,
                    "Cannot " + operation + " when product is " + this.status
            );
        }
    }
}
