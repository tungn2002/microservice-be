package com.lmtung.inventory_service.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.domain.Persistable;

import java.time.Instant;

/**
 * Transactional outbox row captured by Debezium MySQL CDC and routed to Kafka.
 */
@Entity
@Table(
        name = "outbox_events",
        indexes = @Index(name = "idx_inventory_outbox_created_at", columnList = "created_at")
)
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class OutboxEvent implements Persistable<String> {

    @Id
    @Column(nullable = false, length = 36)
    private String id;

    @Column(name = "aggregate_type", nullable = false, length = 64)
    private String aggregateType;

    @Column(name = "aggregate_id", nullable = false, length = 64)
    private String aggregateId;

    @Column(name = "event_type", nullable = false, length = 64)
    private String eventType;

    @Column(name = "route_topic", nullable = false, length = 128)
    private String routeTopic;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String payload;

    @Column(length = 128)
    private String traceparent;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Transient
    @Builder.Default
    private boolean isNew = true;

    @Override
    public boolean isNew() {
        return isNew;
    }

    @PostLoad
    @PostPersist
    void markNotNew() {
        this.isNew = false;
    }
}
