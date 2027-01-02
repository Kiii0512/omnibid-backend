package com.omnibid.service.impl;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.dto.report.ReportRequest;
import com.omnibid.dto.report.ReportTargetSummary;
import com.omnibid.dto.user.UserRef;
import com.omnibid.entity.Auction;
import com.omnibid.entity.Order;
import com.omnibid.entity.Product;
import com.omnibid.entity.Report;
import com.omnibid.entity.Review;
import com.omnibid.entity.Shop;
import com.omnibid.entity.User;
import com.omnibid.enums.AuctionStatus;
import com.omnibid.repository.AuctionRepository;
import com.omnibid.repository.OrderRepository;
import com.omnibid.repository.ProductRepository;
import com.omnibid.repository.ReviewRepository;
import com.omnibid.repository.ShopRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.security.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Component
@RequiredArgsConstructor
public class ReportTargetResolver {

    private static final List<AuctionStatus> OPEN_STATUSES = List.of(AuctionStatus.SCHEDULED, AuctionStatus.ACTIVE);

    private final OrderRepository orderRepository;
    private final ProductRepository productRepository;
    private final UserRepository userRepository;
    private final AuctionRepository auctionRepository;
    private final ShopRepository shopRepository;
    private final ReviewRepository reviewRepository;

    public record BatchTargetData(
            Map<Long, UserRef> reportersById,
            Map<Long, ReportTargetSummary> targetsByReportId
    ) {}

    public void validateCreateTargets(CurrentUser currentUser, ReportRequest request) {
        boolean hasAny = request.reportedProductId() != null
                || request.reportedUserId() != null
                || request.reportedOrderId() != null
                || request.reportedShopId() != null
                || request.reportedReviewId() != null;
        if (!hasAny) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR,
                    "Phải chọn ít nhất một đối tượng báo cáo (sản phẩm, người dùng, đơn hàng, gian hàng hoặc đánh giá)"
            );
        }

        if (request.reportedProductId() != null) {
            Product product = productRepository.findById(request.reportedProductId())
                    .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy sản phẩm #" + request.reportedProductId()));
            if (product.getSellerId().equals(currentUser.id())) {
                throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Không thể tự báo cáo sản phẩm của chính mình");
            }
        }
        if (request.reportedUserId() != null) {
            if (request.reportedUserId().equals(currentUser.id())) {
                throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Không thể tự báo cáo chính mình");
            }
            if (!userRepository.existsById(request.reportedUserId())) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy người dùng #" + request.reportedUserId());
            }
        }
        if (request.reportedOrderId() != null) {
            Order order = orderRepository.findById(request.reportedOrderId())
                    .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy đơn hàng #" + request.reportedOrderId()));
            if (!order.getBuyerId().equals(currentUser.id()) && !order.getSellerId().equals(currentUser.id())) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "Bạn không phải là bên tham gia đơn hàng này");
            }
        }
        if (request.reportedShopId() != null) {
            Shop shop = shopRepository != null
                    ? shopRepository.findById(request.reportedShopId())
                            .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy gian hàng #" + request.reportedShopId()))
                    : null;
            if (shop != null && shop.getOwnerId().equals(currentUser.id())) {
                throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Không thể tự báo cáo gian hàng của chính mình");
            }
        }
        if (request.reportedReviewId() != null) {
            Review review = reviewRepository != null
                    ? reviewRepository.findById(request.reportedReviewId())
                            .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy đánh giá #" + request.reportedReviewId()))
                    : null;
            if (review != null && review.getReviewerId().equals(currentUser.id())) {
                throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Không thể tự báo cáo đánh giá của chính mình");
            }
        }
    }

    public BatchTargetData resolveBatch(List<Report> reports) {
        Set<Long> userIds = new HashSet<>();
        Set<Long> productIds = new HashSet<>();
        Set<Long> orderIds = new HashSet<>();
        Set<Long> shopIds = new HashSet<>();
        Set<Long> reviewIds = new HashSet<>();

        for (Report r : reports) {
            if (r.getReporterId() != null) userIds.add(r.getReporterId());
            if (r.getReportedUserId() != null) userIds.add(r.getReportedUserId());
            if (r.getReportedProductId() != null) productIds.add(r.getReportedProductId());
            if (r.getReportedOrderId() != null) orderIds.add(r.getReportedOrderId());
            if (r.getReportedShopId() != null) shopIds.add(r.getReportedShopId());
            if (r.getReportedReviewId() != null) reviewIds.add(r.getReportedReviewId());
        }

        Map<Long, Review> reviews = (reviewIds.isEmpty() || reviewRepository == null)
                ? Map.of()
                : reviewRepository.findAllById(reviewIds).stream()
                        .collect(Collectors.toMap(Review::getId, Function.identity(), (a, b) -> a));
        reviews.values().forEach(rev -> {
            if (rev.getReviewerId() != null) userIds.add(rev.getReviewerId());
        });

        Map<Long, User> users = userIds.isEmpty()
                ? Map.of()
                : userRepository.findAllById(userIds).stream()
                        .collect(Collectors.toMap(User::getId, Function.identity(), (a, b) -> a));
        Map<Long, Product> products = productIds.isEmpty()
                ? Map.of()
                : productRepository.findAllById(productIds).stream()
                        .collect(Collectors.toMap(Product::getId, Function.identity(), (a, b) -> a));
        Map<Long, Auction> activeAuctionByProduct = new HashMap<>();
        if (!productIds.isEmpty()) {
            for (Auction auc : auctionRepository.findByProductIdInAndStatusIn(productIds, OPEN_STATUSES)) {
                activeAuctionByProduct.putIfAbsent(auc.getProductId(), auc);
            }
        }
        Map<Long, Order> orders = orderIds.isEmpty()
                ? Map.of()
                : orderRepository.findAllById(orderIds).stream()
                        .collect(Collectors.toMap(Order::getId, Function.identity(), (a, b) -> a));
        Map<Long, Shop> shops = (shopIds.isEmpty() || shopRepository == null)
                ? Map.of()
                : shopRepository.findAllById(shopIds).stream()
                        .collect(Collectors.toMap(Shop::getId, Function.identity(), (a, b) -> a));

        Map<Long, UserRef> reporters = new HashMap<>();
        Map<Long, ReportTargetSummary> targetsByReportId = new HashMap<>(reports.size());

        for (Report r : reports) {
            User reporter = users.get(r.getReporterId());
            if (reporter != null) {
                reporters.put(reporter.getId(), new UserRef(reporter.getId(), reporter.getFullName()));
            }
            targetsByReportId.put(r.getId(), buildFromMaps(r, users, products, activeAuctionByProduct, orders, shops, reviews));
        }
        return new BatchTargetData(reporters, targetsByReportId);
    }

    public ReportTargetSummary resolveSingle(Report report) {
        ReportTargetSummary.ProductTarget productTarget = null;
        if (report.getReportedProductId() != null) {
            Product product = productRepository.findById(report.getReportedProductId()).orElse(null);
            if (product != null) {
                Auction activeAuction = auctionRepository
                        .findFirstByProductIdAndStatusIn(product.getId(), OPEN_STATUSES)
                        .orElse(null);
                productTarget = toProductTarget(product, activeAuction);
            }
        }

        ReportTargetSummary.UserTarget userTarget = report.getReportedUserId() != null
                ? userRepository.findById(report.getReportedUserId()).map(this::toUserTarget).orElse(null)
                : null;

        ReportTargetSummary.OrderTarget orderTarget = report.getReportedOrderId() != null
                ? orderRepository.findById(report.getReportedOrderId()).map(this::toOrderTarget).orElse(null)
                : null;

        ReportTargetSummary.ShopTarget shopTarget = (report.getReportedShopId() != null && shopRepository != null)
                ? shopRepository.findById(report.getReportedShopId()).map(this::toShopTarget).orElse(null)
                : null;

        ReportTargetSummary.ReviewTarget reviewTarget = null;
        if (report.getReportedReviewId() != null && reviewRepository != null) {
            Review rev = reviewRepository.findById(report.getReportedReviewId()).orElse(null);
            if (rev != null) {
                String reviewerName = userRepository.findById(rev.getReviewerId()).map(User::getFullName).orElse(null);
                reviewTarget = toReviewTarget(rev, reviewerName);
            }
        }

        return new ReportTargetSummary(productTarget, userTarget, orderTarget, shopTarget, reviewTarget);
    }

    private ReportTargetSummary buildFromMaps(
            Report r,
            Map<Long, User> users,
            Map<Long, Product> products,
            Map<Long, Auction> activeAuctionByProduct,
            Map<Long, Order> orders,
            Map<Long, Shop> shops,
            Map<Long, Review> reviews
    ) {
        Product p = r.getReportedProductId() != null ? products.get(r.getReportedProductId()) : null;
        User u = r.getReportedUserId() != null ? users.get(r.getReportedUserId()) : null;
        Order o = r.getReportedOrderId() != null ? orders.get(r.getReportedOrderId()) : null;
        Shop s = r.getReportedShopId() != null ? shops.get(r.getReportedShopId()) : null;
        Review rev = r.getReportedReviewId() != null ? reviews.get(r.getReportedReviewId()) : null;
        User reviewer = rev != null ? users.get(rev.getReviewerId()) : null;

        return new ReportTargetSummary(
                p != null ? toProductTarget(p, activeAuctionByProduct.get(p.getId())) : null,
                u != null ? toUserTarget(u) : null,
                o != null ? toOrderTarget(o) : null,
                s != null ? toShopTarget(s) : null,
                rev != null ? toReviewTarget(rev, reviewer != null ? reviewer.getFullName() : null) : null
        );
    }

    private ReportTargetSummary.ProductTarget toProductTarget(Product product, Auction activeAuction) {
        ReportTargetSummary.ActiveAuctionRef auctionRef = activeAuction != null
                ? new ReportTargetSummary.ActiveAuctionRef(activeAuction.getId(), activeAuction.getStatus(), activeAuction.getBidCount())
                : null;
        return new ReportTargetSummary.ProductTarget(
                product.getId(), product.getTitle(), product.getStatus(), product.getSellerId(), auctionRef
        );
    }

    private ReportTargetSummary.UserTarget toUserTarget(User u) {
        return new ReportTargetSummary.UserTarget(u.getId(), u.getFullName(), u.getEmail(), u.getRole(), u.getStatus());
    }

    private ReportTargetSummary.OrderTarget toOrderTarget(Order o) {
        return new ReportTargetSummary.OrderTarget(o.getId(), o.getStatus(), o.getBuyerId(), o.getSellerId(), o.getAuctionId());
    }

    private ReportTargetSummary.ShopTarget toShopTarget(Shop s) {
        return new ReportTargetSummary.ShopTarget(s.getId(), s.getShopName(), s.getSlug(), s.getOwnerId(), s.isActive());
    }

    private ReportTargetSummary.ReviewTarget toReviewTarget(Review rev, String reviewerName) {
        return new ReportTargetSummary.ReviewTarget(
                rev.getId(), rev.getOrderId(), rev.getReviewerId(), reviewerName,
                rev.getRevieweeId(), rev.getReviewRole(), rev.getRating(), rev.getComment(), rev.isHidden()
        );
    }
}
