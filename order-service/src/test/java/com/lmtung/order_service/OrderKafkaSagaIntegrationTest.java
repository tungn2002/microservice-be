package com.lmtung.order_service;

import com.lmtung.order_service.dto.OrderLineItemsDto;
import com.lmtung.order_service.dto.OrderRequest;
import com.lmtung.order_service.dto.OrderResponse;
import com.lmtung.order_service.event.OrderCreatedEvent;
import com.lmtung.order_service.event.OrderInventoryResultEvent;
import com.lmtung.order_service.model.Order;
import com.lmtung.order_service.model.OrderStatus;
import com.lmtung.order_service.model.OutboxEvent;
import com.lmtung.order_service.repository.OrderRepository;
import com.lmtung.order_service.repository.OutboxEventRepository;
import com.lmtung.order_service.repository.ProcessedEventRepository;
import com.lmtung.order_service.service.OrderSagaService;
import com.lmtung.order_service.service.OrderService;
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

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@SpringBootTest(properties = {
        "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}",
        "spring.kafka.listener.auto-startup=true"
})
@EmbeddedKafka(
        partitions = 1,
        topics = {"order-inventory-events", "order-inventory-events.DLT"}
)
@DirtiesContext
class OrderKafkaSagaIntegrationTest {

    @Autowired
    private EmbeddedKafkaBroker embeddedKafkaBroker;

    @Autowired
    private OrderService orderService;

    @MockitoSpyBean
    private OrderRepository orderRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private ProcessedEventRepository processedEventRepository;

    @MockitoSpyBean
    private OrderSagaService orderSagaService;

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    private Consumer<String, String> orderInventoryDltTestConsumer;

    @BeforeEach
    void setUp() {
        outboxEventRepository.deleteAll();
        processedEventRepository.deleteAll();
        orderInventoryDltTestConsumer = createDltConsumer();
    }

    @AfterEach
    void tearDown() {
        if (orderInventoryDltTestConsumer != null) {
            orderInventoryDltTestConsumer.close();
        }
        reset(orderRepository, orderSagaService);
    }

    private Consumer<String, String> createDltConsumer() {
        Map<String, Object> props = KafkaTestUtils.consumerProps(
                embeddedKafkaBroker, "test-verifier-order-inventory-dlt-" + UUID.randomUUID(), false
        );
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        Consumer<String, String> consumer = new DefaultKafkaConsumerFactory<>(
                props, new StringDeserializer(), new StringDeserializer()
        ).createConsumer();
        embeddedKafkaBroker.consumeFromAnEmbeddedTopic(consumer, "order-inventory-events.DLT");
        return consumer;
    }

    @Test
    void placeOrder_shouldCommitPendingOrderAndRecordOutboxEventAtomically() throws Exception {
        OrderRequest request = new OrderRequest(List.of(
                new OrderLineItemsDto(10L, new BigDecimal("99.00"), 2)
        ));

        OrderResponse created = orderService.placeOrder(request, UUID.randomUUID().toString());

        assertThat(created.status()).isEqualTo(OrderStatus.PENDING);

        List<OutboxEvent> outboxEvents = outboxEventRepository.findAll();
        assertThat(outboxEvents).hasSize(1);
        OutboxEvent outbox = outboxEvents.get(0);
        assertThat(outbox.getAggregateType()).isEqualTo("Order");
        assertThat(outbox.getAggregateId()).isEqualTo(String.valueOf(created.id()));
        assertThat(outbox.getEventType()).isEqualTo("OrderCreated");
        assertThat(outbox.getRouteTopic()).isEqualTo("order-created-events");

        OrderCreatedEvent event = objectMapper.readValue(outbox.getPayload(), OrderCreatedEvent.class);
        assertThat(event.orderId()).isEqualTo(created.id());
        assertThat(event.orderNumber()).isEqualTo(created.orderNumber());
        assertThat(event.items()).containsExactly(new OrderCreatedEvent.OrderItemEvent(10L, 2));
    }

    @Test
    void placeOrder_whenTransactionRollsBack_shouldNotPersistOutboxEvent() {
        OrderRequest request = new OrderRequest(List.of(
                new OrderLineItemsDto(10L, new BigDecimal("99.00"), 1)
        ));
        doThrow(new RuntimeException("Simulated DB failure")).when(orderRepository).save(any(Order.class));

        assertThatThrownBy(() -> orderService.placeOrder(request, UUID.randomUUID().toString()))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("Simulated DB failure");

        assertThat(outboxEventRepository.count()).isZero();
    }

    @Test
    void inventoryResultConsumer_shouldUpdatePendingOrderAndDeduplicateByDebeziumEventId() throws Exception {
        OrderResponse orderToConfirm = orderService.placeOrder(new OrderRequest(List.of(
                new OrderLineItemsDto(11L, new BigDecimal("20.00"), 1)
        )), UUID.randomUUID().toString());
        OrderResponse orderToCancel = orderService.placeOrder(new OrderRequest(List.of(
                new OrderLineItemsDto(12L, new BigDecimal("30.00"), 5)
        )), UUID.randomUUID().toString());

        String confirmEventId = UUID.randomUUID().toString();
        String cancelEventId = UUID.randomUUID().toString();
        OrderInventoryResultEvent confirmedEvent = new OrderInventoryResultEvent(
                orderToConfirm.id(), orderToConfirm.orderNumber(), OrderStatus.CONFIRMED, null, Instant.now()
        );
        OrderInventoryResultEvent cancelledEvent = new OrderInventoryResultEvent(
                orderToCancel.id(), orderToCancel.orderNumber(), OrderStatus.CANCELLED, "Out of stock", Instant.now()
        );

        sendWithIdHeader("order-inventory-events", String.valueOf(orderToConfirm.id()),
                objectMapper.writeValueAsString(confirmedEvent), confirmEventId);
        sendWithIdHeader("order-inventory-events", String.valueOf(orderToCancel.id()),
                objectMapper.writeValueAsString(cancelledEvent), cancelEventId);

        awaitUntil(() -> {
            Order confirmed = orderRepository.findById(orderToConfirm.id()).orElseThrow();
            Order cancelled = orderRepository.findById(orderToCancel.id()).orElseThrow();
            return confirmed.getStatus() == OrderStatus.CONFIRMED
                    && cancelled.getStatus() == OrderStatus.CANCELLED
                    && processedEventRepository.existsById(confirmEventId)
                    && processedEventRepository.existsById(cancelEventId);
        });

        // Duplicate delivery with same Debezium eventId -> ignored cleanly via processed_events
        sendWithIdHeader("order-inventory-events", String.valueOf(orderToConfirm.id()),
                objectMapper.writeValueAsString(cancelledEvent), confirmEventId);
        Thread.sleep(300);

        Order confirmed = orderRepository.findById(orderToConfirm.id()).orElseThrow();
        Order cancelled = orderRepository.findById(orderToCancel.id()).orElseThrow();
        assertThat(confirmed.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(confirmed.getCancelReason()).isNull();
        assertThat(cancelled.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(cancelled.getCancelReason()).isEqualTo("Out of stock");
    }

    @Test
    void inventoryResultConsumer_whenTransientErrorOccurs_shouldRetryAndEventuallyConfirmOrder() throws Exception {
        OrderResponse order = orderService.placeOrder(new OrderRequest(List.of(
                new OrderLineItemsDto(13L, new BigDecimal("40.00"), 1)
        )), UUID.randomUUID().toString());

        doThrow(new RuntimeException("Temporary DB connection error"))
                .doCallRealMethod()
                .when(orderSagaService).handleInventoryResult(any(), any());

        OrderInventoryResultEvent confirmedEvent = new OrderInventoryResultEvent(
                order.id(), order.orderNumber(), OrderStatus.CONFIRMED, null, Instant.now()
        );
        kafkaTemplate.send("order-inventory-events", String.valueOf(order.id()),
                objectMapper.writeValueAsString(confirmedEvent)).get();

        awaitUntil(() -> orderRepository.findById(order.id()).orElseThrow().getStatus() == OrderStatus.CONFIRMED);
        verify(orderSagaService, times(2)).handleInventoryResult(any(), any());
        assertNoDltRecordForKey(String.valueOf(order.id()));
    }

    @Test
    void inventoryResultConsumer_whenRetriesExhausted_shouldPublishToDlt() throws Exception {
        OrderResponse order = orderService.placeOrder(new OrderRequest(List.of(
                new OrderLineItemsDto(14L, new BigDecimal("50.00"), 1)
        )), UUID.randomUUID().toString());

        doThrow(new RuntimeException("Persistent DB outage"))
                .when(orderSagaService).handleInventoryResult(any(), any());

        OrderInventoryResultEvent confirmedEvent = new OrderInventoryResultEvent(
                order.id(), order.orderNumber(), OrderStatus.CONFIRMED, null, Instant.now()
        );
        String payload = objectMapper.writeValueAsString(confirmedEvent);

        kafkaTemplate.send("order-inventory-events", String.valueOf(order.id()), payload).get();

        ConsumerRecord<String, String> dltRecord = awaitDltRecordForKey(String.valueOf(order.id()));
        assertThat(dltRecord.value()).isEqualTo(payload);
        verify(orderSagaService, times(3)).handleInventoryResult(any(), any());
        assertThat(orderRepository.findById(order.id()).orElseThrow().getStatus()).isEqualTo(OrderStatus.PENDING);
    }

    @Test
    void inventoryResultConsumer_whenMalformedJson_shouldRouteDirectlyToDlt() throws Exception {
        kafkaTemplate.send("order-inventory-events", "bad-key", "{bad-json").get();

        ConsumerRecord<String, String> dltRecord = awaitDltRecordForKey("bad-key");
        assertThat(dltRecord.value()).isEqualTo("{bad-json");
    }

    private void sendWithIdHeader(String topic, String key, String payload, String eventId) throws Exception {
        ProducerRecord<String, String> record = new ProducerRecord<>(topic, key, payload);
        record.headers().add("id", eventId.getBytes(StandardCharsets.UTF_8));
        kafkaTemplate.send(record).get();
    }

    private ConsumerRecord<String, String> awaitDltRecordForKey(String expectedKey) {
        long deadline = System.currentTimeMillis() + 10_000;
        while (System.currentTimeMillis() < deadline) {
            ConsumerRecords<String, String> records = orderInventoryDltTestConsumer.poll(Duration.ofMillis(250));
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
            ConsumerRecords<String, String> records = orderInventoryDltTestConsumer.poll(Duration.ofMillis(100));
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
