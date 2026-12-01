package com.lmtung.inventory_service;

import com.lmtung.inventory_service.event.OrderCreatedEvent;
import com.lmtung.inventory_service.event.OrderInventoryResultEvent;
import com.lmtung.inventory_service.model.Inventory;
import com.lmtung.inventory_service.repository.InventoryRepository;
import com.lmtung.inventory_service.repository.ProcessedOrderRepository;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.test.annotation.DirtiesContext;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}",
        "spring.kafka.listener.auto-startup=true"
})
@EmbeddedKafka(
        partitions = 1,
        topics = {"order-created-events", "order-inventory-events"}
)
@DirtiesContext
class InventoryKafkaSagaIntegrationTest {

    @Autowired
    private EmbeddedKafkaBroker embeddedKafkaBroker;

    @Autowired
    private InventoryRepository inventoryRepository;

    @Autowired
    private ProcessedOrderRepository processedOrderRepository;

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    private Consumer<String, String> inventoryResultTestConsumer;

    @BeforeEach
    void setUp() {
        processedOrderRepository.deleteAll();
        inventoryRepository.deleteAll();

        Map<String, Object> props = KafkaTestUtils.consumerProps(
                embeddedKafkaBroker, "test-inventory-result-verifier-" + UUID.randomUUID(), false
        );
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        inventoryResultTestConsumer = new DefaultKafkaConsumerFactory<>(
                props, new StringDeserializer(), new StringDeserializer()
        ).createConsumer();
        embeddedKafkaBroker.consumeFromAnEmbeddedTopic(inventoryResultTestConsumer, "order-inventory-events");
    }

    @AfterEach
    void tearDown() {
        if (inventoryResultTestConsumer != null) {
            inventoryResultTestConsumer.close();
        }
    }

    @Test
    void orderCreatedEvent_whenStockAvailable_shouldDeductOnceAndEmitConfirmed() throws Exception {
        inventoryRepository.save(Inventory.builder().productId(100L).quantity(10).build());

        OrderCreatedEvent event = new OrderCreatedEvent(
                501L,
                "ORD-501",
                List.of(new OrderCreatedEvent.OrderItemEvent(100L, 4)),
                Instant.now()
        );
        String payload = objectMapper.writeValueAsString(event);

        kafkaTemplate.send("order-created-events", "501", payload).get();

        ConsumerRecord<String, String> firstResult = awaitRecordForKey("501");
        OrderInventoryResultEvent resultEvent = objectMapper.readValue(
                firstResult.value(), OrderInventoryResultEvent.class
        );
        assertThat(resultEvent.orderId()).isEqualTo(501L);
        assertThat(resultEvent.status()).isEqualTo(OrderInventoryResultEvent.OrderResultStatus.CONFIRMED);
        assertThat(inventoryRepository.findByProductId(100L).orElseThrow().getQuantity()).isEqualTo(6);
        assertThat(processedOrderRepository.existsByOrderId(501L)).isTrue();

        // Re-deliver duplicate event -> must not deduct stock a second time
        kafkaTemplate.send("order-created-events", "501", payload).get();
        ConsumerRecord<String, String> duplicateResult = awaitRecordForKey("501");
        assertThat(duplicateResult.key()).isEqualTo("501");
        assertThat(inventoryRepository.findByProductId(100L).orElseThrow().getQuantity()).isEqualTo(6);
    }

    @Test
    void orderCreatedEvent_whenInsufficientStock_shouldRollbackAndEmitCancelled() throws Exception {
        inventoryRepository.save(Inventory.builder().productId(200L).quantity(2).build());

        OrderCreatedEvent event = new OrderCreatedEvent(
                502L,
                "ORD-502",
                List.of(new OrderCreatedEvent.OrderItemEvent(200L, 5)),
                Instant.now()
        );

        kafkaTemplate.send("order-created-events", "502", objectMapper.writeValueAsString(event)).get();

        ConsumerRecord<String, String> record = awaitRecordForKey("502");
        OrderInventoryResultEvent resultEvent = objectMapper.readValue(
                record.value(), OrderInventoryResultEvent.class
        );
        assertThat(resultEvent.orderId()).isEqualTo(502L);
        assertThat(resultEvent.status()).isEqualTo(OrderInventoryResultEvent.OrderResultStatus.CANCELLED);
        assertThat(resultEvent.reason()).contains("Insufficient stock");
        assertThat(inventoryRepository.findByProductId(200L).orElseThrow().getQuantity()).isEqualTo(2);
        assertThat(processedOrderRepository.existsByOrderId(502L)).isFalse();
    }

    private ConsumerRecord<String, String> awaitRecordForKey(String expectedKey) {
        long deadline = System.currentTimeMillis() + 10_000;
        while (System.currentTimeMillis() < deadline) {
            ConsumerRecords<String, String> records = inventoryResultTestConsumer.poll(Duration.ofMillis(250));
            for (ConsumerRecord<String, String> record : records) {
                if (expectedKey.equals(record.key())) {
                    return record;
                }
            }
        }
        throw new AssertionError("Timed out waiting for Kafka record with key=" + expectedKey);
    }
}
