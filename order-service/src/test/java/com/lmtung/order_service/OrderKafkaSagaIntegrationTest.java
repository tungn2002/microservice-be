package com.lmtung.order_service;

import com.lmtung.order_service.dto.OrderLineItemsDto;
import com.lmtung.order_service.dto.OrderRequest;
import com.lmtung.order_service.dto.OrderResponse;
import com.lmtung.order_service.event.OrderCreatedEvent;
import com.lmtung.order_service.event.OrderInventoryResultEvent;
import com.lmtung.order_service.kafka.OrderKafkaProducer;
import com.lmtung.order_service.model.Order;
import com.lmtung.order_service.model.OrderStatus;
import com.lmtung.order_service.repository.OrderRepository;
import com.lmtung.order_service.service.OrderService;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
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
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;

@SpringBootTest(properties = {
        "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}",
        "spring.kafka.listener.auto-startup=true"
})
@EmbeddedKafka(
        partitions = 1,
        topics = {"order-created-events", "order-inventory-events"}
)
@DirtiesContext
class OrderKafkaSagaIntegrationTest {

    @Autowired
    private EmbeddedKafkaBroker embeddedKafkaBroker;

    @Autowired
    private OrderService orderService;

    @MockitoSpyBean
    private OrderRepository orderRepository;

    @MockitoSpyBean
    private OrderKafkaProducer orderKafkaProducer;

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    private Consumer<String, String> orderCreatedTestConsumer;

    @BeforeEach
    void setUp() {
        Map<String, Object> props = KafkaTestUtils.consumerProps(
                embeddedKafkaBroker, "test-order-created-verifier", false
        );
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "latest");
        orderCreatedTestConsumer = new DefaultKafkaConsumerFactory<>(
                props, new StringDeserializer(), new StringDeserializer()
        ).createConsumer();
        embeddedKafkaBroker.consumeFromAnEmbeddedTopic(orderCreatedTestConsumer, "order-created-events");
    }

    @AfterEach
    void tearDown() {
        if (orderCreatedTestConsumer != null) {
            orderCreatedTestConsumer.close();
        }
        reset(orderRepository, orderKafkaProducer);
    }

    @Test
    void placeOrder_shouldCommitPendingOrderAndPublishEventAfterCommit() throws Exception {
        OrderRequest request = new OrderRequest(List.of(
                new OrderLineItemsDto(10L, new BigDecimal("99.00"), 2)
        ));

        OrderResponse created = orderService.placeOrder(request, UUID.randomUUID().toString());

        assertThat(created.status()).isEqualTo(OrderStatus.PENDING);

        ConsumerRecord<String, String> record = KafkaTestUtils.getSingleRecord(
                orderCreatedTestConsumer, "order-created-events", Duration.ofSeconds(10)
        );
        OrderCreatedEvent event = objectMapper.readValue(record.value(), OrderCreatedEvent.class);

        assertThat(record.key()).isEqualTo(String.valueOf(created.id()));
        assertThat(event.orderId()).isEqualTo(created.id());
        assertThat(event.orderNumber()).isEqualTo(created.orderNumber());
        assertThat(event.items()).containsExactly(new OrderCreatedEvent.OrderItemEvent(10L, 2));
    }

    @Test
    void placeOrder_whenTransactionRollsBack_shouldNotPublishOrderCreatedEvent() {
        OrderRequest request = new OrderRequest(List.of(
                new OrderLineItemsDto(10L, new BigDecimal("99.00"), 1)
        ));
        doThrow(new RuntimeException("Simulated DB failure")).when(orderRepository).save(any(Order.class));

        assertThatThrownBy(() -> orderService.placeOrder(request, UUID.randomUUID().toString()))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("Simulated DB failure");

        verify(orderKafkaProducer, never()).sendOrderCreated(any());
    }

    @Test
    void inventoryResultConsumer_shouldUpdatePendingOrderToConfirmedAndCancelled() throws Exception {
        OrderResponse orderToConfirm = orderService.placeOrder(new OrderRequest(List.of(
                new OrderLineItemsDto(11L, new BigDecimal("20.00"), 1)
        )), UUID.randomUUID().toString());
        OrderResponse orderToCancel = orderService.placeOrder(new OrderRequest(List.of(
                new OrderLineItemsDto(12L, new BigDecimal("30.00"), 5)
        )), UUID.randomUUID().toString());

        OrderInventoryResultEvent confirmedEvent = new OrderInventoryResultEvent(
                orderToConfirm.id(), orderToConfirm.orderNumber(), OrderStatus.CONFIRMED, null, Instant.now()
        );
        OrderInventoryResultEvent cancelledEvent = new OrderInventoryResultEvent(
                orderToCancel.id(), orderToCancel.orderNumber(), OrderStatus.CANCELLED, "Out of stock", Instant.now()
        );

        kafkaTemplate.send("order-inventory-events", String.valueOf(orderToConfirm.id()),
                objectMapper.writeValueAsString(confirmedEvent)).get();
        kafkaTemplate.send("order-inventory-events", String.valueOf(orderToCancel.id()),
                objectMapper.writeValueAsString(cancelledEvent)).get();

        awaitUntil(() -> {
            Order confirmed = orderRepository.findById(orderToConfirm.id()).orElseThrow();
            Order cancelled = orderRepository.findById(orderToCancel.id()).orElseThrow();
            return confirmed.getStatus() == OrderStatus.CONFIRMED
                    && cancelled.getStatus() == OrderStatus.CANCELLED;
        });

        Order confirmed = orderRepository.findById(orderToConfirm.id()).orElseThrow();
        Order cancelled = orderRepository.findById(orderToCancel.id()).orElseThrow();
        assertThat(confirmed.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(confirmed.getCancelReason()).isNull();
        assertThat(cancelled.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(cancelled.getCancelReason()).isEqualTo("Out of stock");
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
