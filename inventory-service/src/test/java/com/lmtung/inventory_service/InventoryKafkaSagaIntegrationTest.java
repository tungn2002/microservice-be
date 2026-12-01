package com.lmtung.inventory_service;

import com.lmtung.inventory_service.event.OrderCreatedEvent;
import com.lmtung.inventory_service.event.OrderInventoryResultEvent;
import com.lmtung.inventory_service.model.Inventory;
import com.lmtung.inventory_service.repository.InventoryRepository;
import com.lmtung.inventory_service.repository.ProcessedOrderRepository;
import com.lmtung.inventory_service.service.InventorySagaService;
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
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@SpringBootTest(properties = {
        "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}",
        "spring.kafka.listener.auto-startup=true"
})
@EmbeddedKafka(
        partitions = 1,
        topics = {"order-created-events", "order-created-events.DLT", "order-inventory-events"}
)
@DirtiesContext
class InventoryKafkaSagaIntegrationTest {

    @Autowired
    private EmbeddedKafkaBroker embeddedKafkaBroker;

    @Autowired
    private InventoryRepository inventoryRepository;

    @Autowired
    private ProcessedOrderRepository processedOrderRepository;

    @MockitoSpyBean
    private InventorySagaService inventorySagaService;

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    private Consumer<String, String> inventoryResultTestConsumer;
    private Consumer<String, String> orderCreatedDltTestConsumer;

    @BeforeEach
    void setUp() {
        processedOrderRepository.deleteAll();
        inventoryRepository.deleteAll();

        inventoryResultTestConsumer = createConsumer("order-inventory-events");
        orderCreatedDltTestConsumer = createConsumer("order-created-events.DLT");
    }

    @AfterEach
    void tearDown() {
        if (inventoryResultTestConsumer != null) {
            inventoryResultTestConsumer.close();
        }
        if (orderCreatedDltTestConsumer != null) {
            orderCreatedDltTestConsumer.close();
        }
        reset(inventorySagaService);
    }

    private Consumer<String, String> createConsumer(String topic) {
        Map<String, Object> props = KafkaTestUtils.consumerProps(
                embeddedKafkaBroker, "test-verifier-" + topic + "-" + UUID.randomUUID(), false
        );
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        Consumer<String, String> consumer = new DefaultKafkaConsumerFactory<>(
                props, new StringDeserializer(), new StringDeserializer()
        ).createConsumer();
        embeddedKafkaBroker.consumeFromAnEmbeddedTopic(consumer, topic);
        return consumer;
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

    @Test
    void orderCreatedEvent_whenTransientErrorOccurs_shouldRetryAndEventuallyConfirm() throws Exception {
        inventoryRepository.save(Inventory.builder().productId(300L).quantity(10).build());

        doThrow(new RuntimeException("Temporary DB glitch 1"))
                .doThrow(new RuntimeException("Temporary DB glitch 2"))
                .doCallRealMethod()
                .when(inventorySagaService).processOrderDeduction(any());

        OrderCreatedEvent event = new OrderCreatedEvent(
                503L,
                "ORD-503",
                List.of(new OrderCreatedEvent.OrderItemEvent(300L, 3)),
                Instant.now()
        );

        kafkaTemplate.send("order-created-events", "503", objectMapper.writeValueAsString(event)).get();

        ConsumerRecord<String, String> record = awaitRecordForKey(inventoryResultTestConsumer, "503");
        OrderInventoryResultEvent resultEvent = objectMapper.readValue(
                record.value(), OrderInventoryResultEvent.class
        );
        assertThat(resultEvent.orderId()).isEqualTo(503L);
        assertThat(resultEvent.status()).isEqualTo(OrderInventoryResultEvent.OrderResultStatus.CONFIRMED);
        assertThat(inventoryRepository.findByProductId(300L).orElseThrow().getQuantity()).isEqualTo(7);
        verify(inventorySagaService, times(3)).processOrderDeduction(any());
        assertNoRecordForKey(orderCreatedDltTestConsumer, "503");
    }

    @Test
    void orderCreatedEvent_whenRetriesExhausted_shouldPublishToDltWithoutCancellingOrder() throws Exception {
        inventoryRepository.save(Inventory.builder().productId(400L).quantity(10).build());

        doThrow(new RuntimeException("Persistent DB outage"))
                .when(inventorySagaService).processOrderDeduction(any());

        OrderCreatedEvent event = new OrderCreatedEvent(
                504L,
                "ORD-504",
                List.of(new OrderCreatedEvent.OrderItemEvent(400L, 2)),
                Instant.now()
        );
        String payload = objectMapper.writeValueAsString(event);

        kafkaTemplate.send("order-created-events", "504", payload).get();

        ConsumerRecord<String, String> dltRecord = awaitRecordForKey(orderCreatedDltTestConsumer, "504");
        assertThat(dltRecord.value()).isEqualTo(payload);
        verify(inventorySagaService, times(3)).processOrderDeduction(any());
        assertNoRecordForKey(inventoryResultTestConsumer, "504");
    }

    @Test
    void orderCreatedEvent_whenMalformedJson_shouldRouteDirectlyToDltWithoutRetry() throws Exception {
        kafkaTemplate.send("order-created-events", "505", "{malformed-json").get();

        ConsumerRecord<String, String> dltRecord = awaitRecordForKey(orderCreatedDltTestConsumer, "505");
        assertThat(dltRecord.value()).isEqualTo("{malformed-json");
        verifyNoInteractions(inventorySagaService);
    }

    private ConsumerRecord<String, String> awaitRecordForKey(String expectedKey) {
        return awaitRecordForKey(inventoryResultTestConsumer, expectedKey);
    }

    private ConsumerRecord<String, String> awaitRecordForKey(Consumer<String, String> consumer, String expectedKey) {
        long deadline = System.currentTimeMillis() + 10_000;
        while (System.currentTimeMillis() < deadline) {
            ConsumerRecords<String, String> records = consumer.poll(Duration.ofMillis(250));
            for (ConsumerRecord<String, String> record : records) {
                if (expectedKey.equals(record.key())) {
                    return record;
                }
            }
        }
        throw new AssertionError("Timed out waiting for Kafka record with key=" + expectedKey);
    }

    private void assertNoRecordForKey(Consumer<String, String> consumer, String unexpectedKey) {
        long deadline = System.currentTimeMillis() + 500;
        while (System.currentTimeMillis() < deadline) {
            ConsumerRecords<String, String> records = consumer.poll(Duration.ofMillis(100));
            for (ConsumerRecord<String, String> record : records) {
                if (unexpectedKey.equals(record.key())) {
                    throw new AssertionError("Expected no Kafka record for key=" + unexpectedKey
                            + " but found value=" + record.value());
                }
            }
        }
    }
}
