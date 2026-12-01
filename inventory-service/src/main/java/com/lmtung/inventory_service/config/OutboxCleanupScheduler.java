package com.lmtung.inventory_service.config;

import com.lmtung.inventory_service.repository.OutboxEventRepository;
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
 * Periodically prunes old outbox rows from inventory_service DB.
 */
@Slf4j
@Configuration
@EnableScheduling
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.outbox.cleanup.enabled", havingValue = "true", matchIfMissing = true)
public class OutboxCleanupScheduler {

    private final OutboxEventRepository outboxEventRepository;

    @Value("${app.outbox.retention-days:7}")
    private long outboxRetentionDays = 7;

    @Scheduled(fixedDelayString = "${app.outbox.cleanup-interval-ms:3600000}")
    @Transactional
    public void cleanupExpiredOutbox() {
        Instant cutoff = Instant.now().minus(Duration.ofDays(outboxRetentionDays));
        int deleted = outboxEventRepository.deleteCreatedBefore(cutoff);
        if (deleted > 0) {
            log.info("Cleaned up {} expired inventory outbox_events", deleted);
        }
    }
}
