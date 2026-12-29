-- V9__leader_ending_soon_email.sql
-- Track idempotency of dynamic ending-soon email notifications sent to the current leading bidder.

ALTER TABLE `auctions` ADD COLUMN `leader_ending_soon_email_sent_at` DATETIME(3) NULL DEFAULT NULL;

CREATE INDEX `idx_auctions_leader_ending_soon`
    ON `auctions` (`status`, `leader_ending_soon_email_sent_at`, `end_time`);
