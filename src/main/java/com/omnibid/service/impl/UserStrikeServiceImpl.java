package com.omnibid.service.impl;

import com.omnibid.common.AfterCommitExecutor;
import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.common.NotificationTemplates;
import com.omnibid.config.AppProperties;
import com.omnibid.dto.strike.UserStrikeResponse;
import com.omnibid.dto.strike.UserStrikesOverviewResponse;
import com.omnibid.entity.User;
import com.omnibid.entity.UserStrike;
import com.omnibid.enums.NotificationType;
import com.omnibid.enums.StrikeReasonCode;
import com.omnibid.enums.UserRole;
import com.omnibid.enums.UserStatus;
import com.omnibid.repository.UserRepository;
import com.omnibid.repository.UserStrikeRepository;
import com.omnibid.security.CurrentUser;
import com.omnibid.security.RefreshTokenService;
import com.omnibid.service.EmailService;
import com.omnibid.service.NotificationService;
import com.omnibid.service.UserStrikeService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
public class UserStrikeServiceImpl implements UserStrikeService {

    private final UserRepository userRepository;
    private final UserStrikeRepository userStrikeRepository;
    private final RefreshTokenService refreshTokenService;
    private final NotificationService notificationService;
    private final EmailService emailService;
    private final AfterCommitExecutor afterCommitExecutor;
    private final AppProperties appProperties;
    private final Clock clock;

    @Override
    @Transactional
    public Optional<UserStrikeResponse> recordAutoStrike(
            Long userId,
            Long orderId,
            Long auctionId,
            StrikeReasonCode reasonCode,
            String reasonDetail
    ) {
        if (userId == null || reasonCode == null) {
            return Optional.empty();
        }
        User user = userRepository.findById(userId).orElse(null);
        if (user == null) {
            log.warn("Skip auto-strike because user {} does not exist (orderId={})", userId, orderId);
            return Optional.empty();
        }
        if (user.getRole() == UserRole.ADMIN) {
            log.warn("Skip auto-strike for ADMIN userId={} orderId={} reason={}", userId, orderId, reasonCode);
            return Optional.empty();
        }
        return Optional.of(recordStrikeInternal(user, orderId, auctionId, reasonCode, reasonDetail, null));
    }

    @Override
    @Transactional(readOnly = true)
    public UserStrikesOverviewResponse getMyStrikes(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy người dùng"));
        return buildOverview(user);
    }

    @Override
    @Transactional(readOnly = true)
    public UserStrikesOverviewResponse getUserStrikesForAdmin(CurrentUser admin, Long userId) {
        requireAdmin(admin);
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy người dùng"));
        return buildOverview(user);
    }

    @Override
    @Transactional
    public UserStrikeResponse addManualStrike(CurrentUser admin, Long userId, String reasonDetail) {
        requireAdmin(admin);
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy người dùng"));
        if (user.getRole() == UserRole.ADMIN) {
            throw new BusinessException(ErrorCode.CANNOT_STRIKE_ADMIN);
        }
        String normalizedDetail = reasonDetail != null ? reasonDetail.trim() : null;
        UserStrikeResponse response = recordStrikeInternal(
                user, null, null, StrikeReasonCode.MANUAL_ADMIN, normalizedDetail, admin.id()
        );
        log.info("Admin {} action=STRIKE_ADD target=USER:{} strikeId={} detail={}",
                admin.id(), userId, response.id(), normalizedDetail);
        return response;
    }

    @Override
    @Transactional
    public UserStrikeResponse revokeStrike(CurrentUser admin, Long userId, Long strikeId, String revokeReason) {
        requireAdmin(admin);
        if (!userRepository.existsById(userId)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy người dùng");
        }
        UserStrike strike = userStrikeRepository.findByIdAndUserId(strikeId, userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy cảnh báo"));
        if (strike.isRevoked()) {
            throw new BusinessException(ErrorCode.STRIKE_ALREADY_REVOKED);
        }

        Instant now = clock.instant();
        String normalizedReason = (revokeReason != null && !revokeReason.isBlank()) ? revokeReason.trim() : null;
        strike.setRevokedAt(now);
        strike.setRevokedBy(admin.id());
        strike.setRevokeReason(normalizedReason);
        UserStrike saved = userStrikeRepository.save(strike);

        int activeCount = (int) userStrikeRepository.countByUserIdAndRevokedAtIsNull(userId);
        userRepository.updateWarningCount(userId, activeCount);

        log.info("Admin {} action=STRIKE_REVOKE target=USER:{} strikeId={} newWarningCount={}",
                admin.id(), userId, strikeId, activeCount);
        return UserStrikeResponse.from(saved);
    }

    private UserStrikeResponse recordStrikeInternal(
            User user,
            Long orderId,
            Long auctionId,
            StrikeReasonCode reasonCode,
            String reasonDetail,
            Long createdBy
    ) {
        if (orderId != null) {
            Optional<UserStrike> existing = userStrikeRepository.findByOrderIdAndReasonCode(orderId, reasonCode);
            if (existing.isPresent()) {
                return UserStrikeResponse.from(existing.get());
            }
        }

        UserStrike entity = UserStrike.builder()
                .userId(user.getId())
                .orderId(orderId)
                .auctionId(auctionId)
                .reasonCode(reasonCode)
                .reasonDetail(reasonDetail)
                .createdBy(createdBy)
                .build();

        UserStrike saved;
        try {
            saved = userStrikeRepository.saveAndFlush(entity);
        } catch (DataIntegrityViolationException ex) {
            if (orderId != null) {
                Optional<UserStrike> concurrent = userStrikeRepository.findByOrderIdAndReasonCode(orderId, reasonCode);
                if (concurrent.isPresent()) {
                    return UserStrikeResponse.from(concurrent.get());
                }
            }
            throw ex;
        }

        int activeCount = (int) userStrikeRepository.countByUserIdAndRevokedAtIsNull(user.getId());
        userRepository.updateWarningCount(user.getId(), activeCount);

        int maxWarnings = Math.max(1, appProperties.getModeration().getMaxWarningsBeforeBan());
        Instant now = clock.instant();

        if (activeCount < maxWarnings) {
            notificationService.notify(
                    user.getId(),
                    NotificationType.ACCOUNT_WARNING,
                    NotificationTemplates.accountWarningTitle(activeCount, maxWarnings),
                    NotificationTemplates.accountWarningContent(activeCount, maxWarnings, reasonDetail),
                    "USER",
                    user.getId()
            );
            EmailService.AccountModerationEmailPayload emailPayload = new EmailService.AccountModerationEmailPayload(
                    user.getEmail(),
                    user.getFullName(),
                    activeCount,
                    maxWarnings,
                    reasonDetail,
                    null
            );
            afterCommitExecutor.runAfterCommit(() -> emailService.sendAccountWarningEmail(emailPayload));
        } else {
            String banReason = "Tự động khóa do đạt " + activeCount + "/" + maxWarnings
                    + " cảnh báo không thanh toán hoặc hủy đơn đấu giá";
            if (user.getStatus() != UserStatus.BANNED) {
                userRepository.banUserWithReason(user.getId(), UserStatus.BANNED, now, banReason);
                refreshTokenService.revokeAllForUser(user.getId());
            }
            notificationService.notify(
                    user.getId(),
                    NotificationType.ACCOUNT_BANNED,
                    NotificationTemplates.accountBannedTitle(),
                    NotificationTemplates.accountBannedContent(banReason),
                    "USER",
                    user.getId()
            );
            EmailService.AccountModerationEmailPayload emailPayload = new EmailService.AccountModerationEmailPayload(
                    user.getEmail(),
                    user.getFullName(),
                    activeCount,
                    maxWarnings,
                    reasonDetail,
                    banReason
            );
            afterCommitExecutor.runAfterCommit(() -> emailService.sendAccountBannedEmail(emailPayload));
            log.warn("Auto-banned userId={} after reaching {}/{} warnings (strikeId={})",
                    user.getId(), activeCount, maxWarnings, saved.getId());
        }

        return UserStrikeResponse.from(saved);
    }

    private void requireAdmin(CurrentUser admin) {
        if (admin == null || !admin.isAdmin()) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Yêu cầu quyền quản trị viên");
        }
    }

    private UserStrikesOverviewResponse buildOverview(User user) {
        int maxWarnings = Math.max(1, appProperties.getModeration().getMaxWarningsBeforeBan());
        List<UserStrikeResponse> strikes = userStrikeRepository
                .findByUserIdOrderByCreatedAtDescIdDesc(user.getId())
                .stream()
                .map(UserStrikeResponse::from)
                .toList();
        return new UserStrikesOverviewResponse(
                user.getWarningCount(),
                maxWarnings,
                user.getStatus(),
                user.getBannedAt(),
                user.getBanReason(),
                strikes
        );
    }
}
