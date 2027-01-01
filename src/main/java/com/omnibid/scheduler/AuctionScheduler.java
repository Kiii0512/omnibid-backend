package com.omnibid.scheduler;

import com.omnibid.service.AuctionAlertService;
import com.omnibid.service.AuctionService;
import com.omnibid.service.SavedSearchMatcherService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

@Slf4j
@Component
public class AuctionScheduler {

    private final AuctionService auctionService;
    private final AuctionAlertService auctionAlertService;
    private final SavedSearchMatcherService savedSearchMatcherService;

    @Autowired
    public AuctionScheduler(
            AuctionService auctionService,
            AuctionAlertService auctionAlertService,
            SavedSearchMatcherService savedSearchMatcherService
    ) {
        this.auctionService = auctionService;
        this.auctionAlertService = auctionAlertService;
        this.savedSearchMatcherService = savedSearchMatcherService;
    }

    public AuctionScheduler(AuctionService auctionService, AuctionAlertService auctionAlertService) {
        this(auctionService, auctionAlertService, null);
    }

    public AuctionScheduler(AuctionService auctionService) {
        this(auctionService, null, null);
    }

    @Scheduled(fixedDelayString = "${app.scheduler.interval-seconds:10}", timeUnit = TimeUnit.SECONDS)
    public void scheduleAuctionStatusTransitions() {
        try {
            auctionService.startScheduledAuctions();
        } catch (Exception e) {
            log.error("Error during starting scheduled auctions", e);
        }

        try {
            auctionService.closeEndedAuctions();
        } catch (Exception e) {
            log.error("Error during closing ended auctions", e);
        }

        if (auctionAlertService != null) {
            try {
                auctionAlertService.notifyOpeningSoonWatchers();
            } catch (Exception e) {
                log.error("Error during sending opening-soon watchlist notifications", e);
            }

            try {
                auctionAlertService.notifyEndingSoonAuctions();
            } catch (Exception e) {
                log.error("Error during sending ending-soon auction notifications", e);
            }

            try {
                auctionAlertService.notifyLeadersEndingSoon();
            } catch (Exception e) {
                log.error("Error during sending leader ending-soon emails", e);
            }

            try {
                auctionAlertService.dispatchPendingWinnerEmails();
            } catch (Exception e) {
                log.error("Error during dispatching pending winner emails", e);
            }
        }

        if (savedSearchMatcherService != null) {
            try {
                savedSearchMatcherService.matchPendingActiveAuctions();
            } catch (Exception e) {
                log.error("Error during matching saved searches for active auctions", e);
            }
        }
    }
}

