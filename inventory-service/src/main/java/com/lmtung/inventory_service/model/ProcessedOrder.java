package com.lmtung.inventory_service.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * Records orders whose stock deduction has already been committed to enforce Kafka consumer idempotency.
 */
@Entity
@Table(name = "processed_orders")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ProcessedOrder {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private Long orderId;

    @Column(name = "event_id", length = 64, unique = true)
    private String eventId;

    @Column(nullable = false, length = 32)
    private String status;

    @Column(length = 500)
    private String reason;

    @Column(nullable = false)
    private Instant processedAt;
}
