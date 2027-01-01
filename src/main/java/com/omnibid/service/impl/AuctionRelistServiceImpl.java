package com.omnibid.service.impl;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.config.AppProperties;
import com.omnibid.dto.auction.AuctionDetailResponse;
import com.omnibid.dto.auction.RelistAuctionRequest;
import com.omnibid.entity.Auction;
import com.omnibid.entity.Order;
import com.omnibid.entity.Product;
import com.omnibid.entity.User;
import com.omnibid.enums.AuctionStatus;
import com.omnibid.enums.OrderStatus;
import com.omnibid.enums.ProductStatus;
import com.omnibid.mapper.AuctionMapper;
import com.omnibid.repository.AuctionRepository;
import com.omnibid.repository.OrderRepository;
import com.omnibid.repository.ProductImageRepository;
import com.omnibid.repository.ProductRepository;
import com.omnibid.repository.UserRepository;
import com.omnibid.service.AuctionRelistService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuctionRelistServiceImpl implements AuctionRelistService {

    private static final List<AuctionStatus> OPEN_STATUSES = List.of(AuctionStatus.SCHEDULED, AuctionStatus.ACTIVE);
    private static final Duration DEFAULT_START_DELAY = Duration.ofMinutes(5);

    private final AuctionRepository auctionRepository;
    private final OrderRepository orderRepository;
    private final ProductRepository productRepository;
    private final ProductImageRepository productImageRepository;
    private final UserRepository userRepository;
    private final AuctionMapper auctionMapper;
    private final AppProperties appProperties;
    private final Clock clock;

    @Override
    @Transactional
    public AuctionDetailResponse relistAuction(Long sellerId, Long sourceAuctionId, RelistAuctionRequest request) {
        User seller = userRepository.findById(sellerId).orElse(null);
        if (seller != null) {
            if (seller.isBanned()) {
                throw new BusinessException(ErrorCode.ACCOUNT_BANNED);
            }
            if (!seller.isEmailVerified()) {
                throw new BusinessException(ErrorCode.EMAIL_NOT_VERIFIED);
            }
        }

        Auction source = auctionRepository.findById(sourceAuctionId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy phiên đấu giá nguồn"));

        if (!source.getSellerId().equals(sellerId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Bạn không sở hữu phiên đấu giá này");
        }

        validateSourceEligibleForRelist(source);

        Product product = productRepository.findByIdForUpdate(source.getProductId())
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy sản phẩm"));

        if (!product.getSellerId().equals(sellerId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Bạn không sở hữu sản phẩm này");
        }
        if (product.getStatus() != ProductStatus.AVAILABLE) {
            throw new BusinessException(
                    ErrorCode.AUCTION_NOT_RELISTABLE,
                    "Sản phẩm không ở trạng thái AVAILABLE để đăng lại"
            );
        }

        long imageCount = productImageRepository.countByProductId(product.getId());
        if (imageCount < 1 || imageCount > 5) {
            throw new BusinessException(
                    ErrorCode.AUCTION_NOT_RELISTABLE,
                    "Sản phẩm phải có từ 1 đến 5 ảnh trước khi đăng lại phiên"
            );
        }
        if (auctionRepository.findFirstByProductIdAndStatusIn(product.getId(), OPEN_STATUSES).isPresent()) {
            throw new BusinessException(
                    ErrorCode.AUCTION_NOT_RELISTABLE,
                    "Sản phẩm đang có phiên đấu giá mở khác"
            );
        }

        Instant now = Instant.now(clock);
        RelistAuctionRequest safeReq = request != null
                ? request
                : new RelistAuctionRequest(null, null, null, null, null);

        BigDecimal startPrice = safeReq.startingPrice() != null ? safeReq.startingPrice() : source.getStartPrice();
        BigDecimal bidIncrement = safeReq.bidIncrement() != null ? safeReq.bidIncrement() : source.getBidIncrement();
        BigDecimal reservePrice = safeReq.reservePrice() != null ? safeReq.reservePrice() : source.getReservePrice();

        Duration minDuration = appProperties.getAuction().getMinDurationMinutes();
        Duration maxDuration = appProperties.getAuction().getMaxDurationDays();
        Instant startTime = safeReq.startTime() != null ? safeReq.startTime() : now.plus(DEFAULT_START_DELAY);
        Instant endTime = safeReq.endTime() != null
                ? safeReq.endTime()
                : startTime.plus(resolveDefaultDuration(source, minDuration, maxDuration));

        validateScheduleAndPrices(startPrice, bidIncrement, reservePrice, startTime, endTime, now, minDuration, maxDuration);

        product.markInAuction();
        productRepository.save(product);

        Auction relisted = Auction.builder()
                .productId(product.getId())
                .sellerId(sellerId)
                .startPrice(startPrice)
                .bidIncrement(bidIncrement)
                .reservePrice(reservePrice)
                .currentPrice(startPrice)
                .highestBidderId(null)
                .bidCount(0)
                .startTime(startTime)
                .endTime(endTime)
                .status(AuctionStatus.SCHEDULED)
                .relistedFromAuctionId(source.getId())
                .build();

        Auction saved;
        try {
            saved = auctionRepository.saveAndFlush(relisted);
        } catch (DataIntegrityViolationException ex) {
            log.warn("Duplicate open auction constraint on relist for productId={}", product.getId());
            throw new BusinessException(ErrorCode.CONFLICT, "Sản phẩm đã có phiên đấu giá đang mở");
        }

        log.info("Relisted auction id={} from sourceAuctionId={} for productId={} by sellerId={}",
                saved.getId(), source.getId(), product.getId(), sellerId);
        return auctionMapper.toDetail(saved, product, sellerId);
    }

    private void validateSourceEligibleForRelist(Auction source) {
        AuctionStatus status = source.getStatus();
        if (status == AuctionStatus.UNSOLD || status == AuctionStatus.CANCELLED) {
            return;
        }
        if (status == AuctionStatus.ENDED) {
            Order order = orderRepository.findByAuctionId(source.getId()).orElse(null);
            if (order != null && (order.getStatus() == OrderStatus.EXPIRED || order.getStatus() == OrderStatus.CANCELLED)) {
                return;
            }
        }
        throw new BusinessException(
                ErrorCode.AUCTION_NOT_RELISTABLE,
                "Chỉ được đăng lại từ phiên UNSOLD, CANCELLED hoặc ENDED có đơn hàng đã EXPIRED/CANCELLED"
        );
    }

    private Duration resolveDefaultDuration(Auction source, Duration minDuration, Duration maxDuration) {
        Duration base = (source.getStartTime() != null && source.getEndTime() != null)
                ? Duration.between(source.getStartTime(), source.getEndTime())
                : minDuration;
        if (base.compareTo(minDuration) < 0) {
            return minDuration;
        }
        if (base.compareTo(maxDuration) > 0) {
            return maxDuration;
        }
        return base;
    }

    private void validateScheduleAndPrices(
            BigDecimal startPrice,
            BigDecimal bidIncrement,
            BigDecimal reservePrice,
            Instant startTime,
            Instant endTime,
            Instant now,
            Duration minDuration,
            Duration maxDuration
    ) {
        if (startPrice == null || startPrice.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR,
                    "Giá khởi điểm phải lớn hơn 0",
                    Map.of("fields", Map.of("startingPrice", "Giá khởi điểm phải lớn hơn 0"))
            );
        }
        if (bidIncrement == null || bidIncrement.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR,
                    "Bước giá phải lớn hơn 0",
                    Map.of("fields", Map.of("bidIncrement", "Bước giá phải lớn hơn 0"))
            );
        }
        if (reservePrice != null && reservePrice.compareTo(startPrice) < 0) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR,
                    "Giá sàn phải lớn hơn hoặc bằng giá khởi điểm",
                    Map.of("fields", Map.of("reservePrice", "Giá sàn phải lớn hơn hoặc bằng giá khởi điểm"))
            );
        }
        if (startTime == null || !startTime.isAfter(now)) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR,
                    "Thời gian bắt đầu phải ở tương lai",
                    Map.of("fields", Map.of("startTime", "Thời gian bắt đầu phải lớn hơn thời điểm hiện tại"))
            );
        }
        if (endTime == null || !endTime.isAfter(startTime)) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR,
                    "Thời gian kết thúc phải sau thời gian bắt đầu",
                    Map.of("fields", Map.of("endTime", "Thời gian kết thúc phải sau thời gian bắt đầu"))
            );
        }
        Duration duration = Duration.between(startTime, endTime);
        if (duration.compareTo(minDuration) < 0 || duration.compareTo(maxDuration) > 0) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR,
                    "Thời lượng phiên đấu giá không hợp lệ",
                    Map.of("fields", Map.of("endTime", "Thời lượng phiên phải nằm trong khoảng từ "
                            + minDuration.toMinutes() + " phút đến " + maxDuration.toDays() + " ngày"))
            );
        }
    }
}
