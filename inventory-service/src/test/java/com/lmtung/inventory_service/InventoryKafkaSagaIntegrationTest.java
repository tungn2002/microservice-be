package com.lmtung.inventory_service;

import com.lmtung.inventory_service.event.OrderCreatedEvent;
import com.lmtung.inventory_service.event.OrderInventoryResultEvent;
import com.lmtung.inventory_service.model.Inventory;
import com.lmtung.inventory_service.model.OutboxEvent;
import com.lmtung.inventory_service.model.ProcessedOrder;
import com.lmtung.inventory_service.repository.InventoryRepository;
import com.lmtung.inventory_service.repository.OutboxEventRepository;
import com.lmtung.inventory_service.repository.ProcessedOrderRepository;
import com.lmtung.inventory_service.service.InventorySagaService;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.producer.ProducerRecord;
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

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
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
        topics = {"order-created-events", "order-created-events.DLT"}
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
    private OutboxEventRepository outboxEventRepository;

    @MockitoSpyBean
    private InventorySagaService inventorySagaService;

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    private Consumer<String, String> orderCreatedDltTestConsumer;

    @BeforeEach
    void setUp() {
        outboxEventRepository.deleteAll();
        processedOrderRepository.deleteAll();
        inventoryRepository.deleteAll();
        orderCreatedDltTestConsumer = createDltConsumer();
    }

    @AfterEach
    void tearDown() {
        if (orderCreatedDltTestConsumer != null) {
            orderCreatedDltTestConsumer.close();
        }
        reset(inventorySagaService);
    }

    private Consumer<String, String> createDltConsumer() {
        Map<String, Object> props = KafkaTestUtils.consumerProps(
                embeddedKafkaBroker, "test-verifier-order-created-dlt-" + UUID.randomUUID(), false
        );
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        Consumer<String, String> consumer = new DefaultKafkaConsumerFactory<>(
                props, new StringDeserializer(), new StringDeserializer()
        ).createConsumer();
        embeddedKafkaBroker.consumeFromAnEmbeddedTopic(consumer, "order-created-events.DLT");
        return consumer;
    }

    @Test
    void orderCreatedEvent_whenStockAvailable_shouldDeductOnceAndRecordConfirmedOutbox() throws Exception {
        inventoryRepository.save(Inventory.builder().productId(100L).quantity(10).build());

        String eventId = UUID.randomUUID().toString();
        OrderCreatedEvent event = new OrderCreatedEvent(
                501L,
                "ORD-501",
                List.of(new OrderCreatedEvent.OrderItemEvent(100L, 4)),
                Instant.now()
        );
        String payload = objectMapper.writeValueAsString(event);

        sendWithIdHeader("501", payload, eventId);

        awaitUntil(() -> outboxEventRepository.findAll().stream()
                .anyMatch(o -> "501".equals(o.getAggregateId())));

        assertThat(inventoryRepository.findByProductId(100L).orElseThrow().getQuantity()).isEqualTo(6);
        ProcessedOrder processed = processedOrderRepository.findAll().get(0);
        assertThat(processed.getOrderId()).isEqualTo(501L);
        assertThat(processed.getEventId()).isEqualTo(eventId);
        assertThat(processed.getStatus()).isEqualTo("CONFIRMED");

        OutboxEvent outbox = outboxEventRepository.findAll().get(0);
        assertThat(outbox.getEventType()).isEqualTo("OrderInventoryConfirmed");
        assertThat(outbox.getRouteTopic()).isEqualTo("order-inventory-events");
        OrderInventoryResultEvent resultEvent = objectMapper.readValue(
                outbox.getPayload(), OrderInventoryResultEvent.class
        );
        assertThat(resultEvent.orderId()).isEqualTo(501L);
        assertThat(resultEvent.status()).isEqualTo(OrderInventoryResultEvent.OrderResultStatus.CONFIRMED);

        // Re-deliver duplicate event -> must not deduct stock or create a second outbox row
        sendWithIdHeader("501", payload, eventId);
        Thread.sleep(300);

        assertThat(inventoryRepository.findByProductId(100L).orElseThrow().getQuantity()).isEqualTo(6);
        assertThat(outboxEventRepository.count()).isEqualTo(1);
    }

    @Test
    void orderCreatedEvent_whenInsufficientStock_shouldRollbackStockAndRecordCancelledOutbox() throws Exception {
        inventoryRepository.save(Inventory.builder().productId(200L).quantity(2).build());

        String eventId = UUID.randomUUID().toString();
        OrderCreatedEvent event = new OrderCreatedEvent(
                502L,
                "ORD-502",
                List.of(new OrderCreatedEvent.OrderItemEvent(200L, 5)),
                Instant.now()
        );

        sendWithIdHeader("502", objectMapper.writeValueAsString(event), eventId);

        awaitUntil(() -> outboxEventRepository.findAll().stream()
                .anyMatch(o -> "502".equals(o.getAggregateId())));

        assertThat(inventoryRepository.findByProductId(200L).orElseThrow().getQuantity()).isEqualTo(2);
        ProcessedOrder processed = processedOrderRepository.findAll().get(0);
        assertThat(processed.getOrderId()).isEqualTo(502L);
        assertThat(processed.getStatus()).isEqualTo("CANCELLED");

        OutboxEvent outbox = outboxEventRepository.findAll().get(0);
        assertThat(outbox.getEventType()).isEqualTo("OrderInventoryCancelled");
        OrderInventoryResultEvent resultEvent = objectMapper.readValue(
                outbox.getPayload(), OrderInventoryResultEvent.class
        );
        assertThat(resultEvent.orderId()).isEqualTo(502L);
        assertThat(resultEvent.status()).isEqualTo(OrderInventoryResultEvent.OrderResultStatus.CANCELLED);
        assertThat(resultEvent.reason()).contains("Insufficient stock");
    }

    @Test
    void orderCreatedEvent_whenTransientErrorOccurs_shouldRetryAndEventuallyRecordConfirmedOutbox() throws Exception {
        inventoryRepository.save(Inventory.builder().productId(300L).quantity(10).build());

        doThrow(new RuntimeException("Temporary DB glitch 1"))
                .doThrow(new RuntimeException("Temporary DB glitch 2"))
                .doCallRealMethod()
                .when(inventorySagaService).processOrderDeduction(any(), any());

        OrderCreatedEvent event = new OrderCreatedEvent(
                503L,
                "ORD-503",
                List.of(new OrderCreatedEvent.OrderItemEvent(300L, 3)),
                Instant.now()
        );

        kafkaTemplate.send("order-created-events", "503", objectMapper.writeValueAsString(event)).get();

        awaitUntil(() -> outboxEventRepository.findAll().stream()
                .anyMatch(o -> "503".equals(o.getAggregateId())));

        assertThat(inventoryRepository.findByProductId(300L).orElseThrow().getQuantity()).isEqualTo(7);
        verify(inventorySagaService, times(3)).processOrderDeduction(any(), any());
        assertNoDltRecordForKey("503");
    }

    @Test
    void orderCreatedEvent_whenRetriesExhausted_shouldPublishToDltWithoutOutbox() throws Exception {
        inventoryRepository.save(Inventory.builder().productId(400L).quantity(10).build());

        doThrow(new RuntimeException("Persistent DB outage"))
                .when(inventorySagaService).processOrderDeduction(any(), any());

        OrderCreatedEvent event = new OrderCreatedEvent(
                504L,
                "ORD-504",
                List.of(new OrderCreatedEvent.OrderItemEvent(400L, 2)),
                Instant.now()
        );
        String payload = objectMapper.writeValueAsString(event);

        kafkaTemplate.send("order-created-events", "504", payload).get();

        ConsumerRecord<String, String> dltRecord = awaitDltRecordForKey("504");
        assertThat(dltRecord.value()).isEqualTo(payload);
        verify(inventorySagaService, times(3)).processOrderDeduction(any(), any());
        assertThat(outboxEventRepository.count()).isZero();
    }

    @Test
    void orderCreatedEvent_whenMalformedJson_shouldRouteDirectlyToDltWithoutRetry() throws Exception {
        kafkaTemplate.send("order-created-events", "505", "{malformed-json").get();

        ConsumerRecord<String, String> dltRecord = awaitDltRecordForKey("505");
        assertThat(dltRecord.value()).isEqualTo("{malformed-json");
        verifyNoInteractions(inventorySagaService);
    }

    private void sendWithIdHeader(String key, String payload, String eventId) throws Exception {
        ProducerRecord<String, String> record = new ProducerRecord<>("order-created-events", key, payload);
        record.headers().add("id", eventId.getBytes(StandardCharsets.UTF_8));
        kafkaTemplate.send(record).get();
    }

    private ConsumerRecord<String, String> awaitDltRecordForKey(String expectedKey) {
        long deadline = System.currentTimeMillis() + 10_000;
        while (System.currentTimeMillis() < deadline) {
            ConsumerRecords<String, String> records = orderCreatedDltTestConsumer.poll(Duration.ofMillis(250));
            for (ConsumerRecord<String, String> record : records) {
                if (expectedKey.equals(record.key())) {
                    return record;
                }
            }
        }
        throw new AssertionError("Timed out waiting for DLT record with key=" + expectedKey);
    }

    private void assertNoDltRecordForKey(String unexpectedKey) {
        long deadline = System.currentTimeMillis() + 500;
        while (System.currentTimeMillis() < deadline) {
            ConsumerRecords<String, String> records = orderCreatedDltTestConsumer.poll(Duration.ofMillis(100));
            for (ConsumerRecord<String, String> record : records) {
                if (unexpectedKey.equals(record.key())) {
                    throw new AssertionError("Expected no DLT record for key=" + unexpectedKey
                            + " but found value=" + record.value());
                }
            }
        }
    }

    private void awaitUntil(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 10_000;
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(100);
        }
        assertThat(condition.getAsBoolean()).isTrue();
    }
}
