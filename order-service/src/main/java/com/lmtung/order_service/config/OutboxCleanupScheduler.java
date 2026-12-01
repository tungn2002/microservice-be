package com.lmtung.order_service.config;

import com.lmtung.order_service.repository.IdempotencyRecordRepository;
import com.lmtung.order_service.repository.OutboxEventRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;

/**
 * Periodically prunes old outbox rows and expired idempotency records so MySQL tables stay bounded.
 */
@Slf4j
@Configuration
@EnableScheduling
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.outbox.cleanup.enabled", havingValue = "true", matchIfMissing = true)
public class OutboxCleanupScheduler {

    private final OutboxEventRepository outboxEventRepository;
    private final IdempotencyRecordRepository idempotencyRecordRepository;

    @Value("${app.outbox.retention-days:7}")
    private long outboxRetentionDays = 7;

    @Scheduled(fixedDelayString = "${app.outbox.cleanup-interval-ms:3600000}")
    @Transactional
    public void cleanupExpiredRecords() {
        Instant now = Instant.now();
        Instant outboxCutoff = now.minus(Duration.ofDays(outboxRetentionDays));

        int deletedOutbox = outboxEventRepository.deleteCreatedBefore(outboxCutoff);
        int deletedIdempotency = idempotencyRecordRepository.deleteExpiredBefore(now);

        if (deletedOutbox > 0 || deletedIdempotency > 0) {
            log.info("Cleaned up {} outbox_events and {} expired idempotency_records",
                    deletedOutbox, deletedIdempotency);
        }
    }
}
