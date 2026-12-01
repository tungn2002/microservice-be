package com.lmtung.order_service.kafka;

import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.common.TopicPartition;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.ExponentialBackOffWithMaxRetries;
import tools.jackson.core.JacksonException;

import java.time.Duration;

/**
 * Configures Kafka consumer retry with exponential backoff and dead-letter topic publishing.
 */
@Slf4j
@Configuration
public class OrderKafkaConfig {

    @Bean
    public CommonErrorHandler kafkaErrorHandler(
            KafkaTemplate<String, String> kafkaTemplate,
            @Value("${app.kafka.topics.order-inventory:order-inventory-events}") String orderInventoryTopic,
            @Value("${app.kafka.topics.order-inventory-dlt:order-inventory-events.DLT}") String orderInventoryDltTopic,
            @Value("${app.kafka.retry.max-retries:3}") int maxRetries,
            @Value("${app.kafka.retry.initial-interval-ms:1000}") long initialIntervalMs,
            @Value("${app.kafka.retry.multiplier:2.0}") double multiplier,
            @Value("${app.kafka.retry.max-interval-ms:5000}") long maxIntervalMs,
            @Value("${app.kafka.producer.send-timeout-ms:5000}") long sendTimeoutMs
    ) {
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(
                kafkaTemplate,
                (record, ex) -> {
                    String targetTopic = orderInventoryTopic.equals(record.topic())
                            ? orderInventoryDltTopic
                            : record.topic() + ".DLT";
                    log.error("Routing failed Kafka record from topic={} partition={} offset={} key={} to DLT topic={}",
                            record.topic(), record.partition(), record.offset(), record.key(), targetTopic, ex);
                    return new TopicPartition(targetTopic, record.partition());
                }
        );
        recoverer.setFailIfSendResultIsError(true);
        recoverer.setWaitForSendResultTimeout(Duration.ofMillis(sendTimeoutMs));

        ExponentialBackOffWithMaxRetries backOff = new ExponentialBackOffWithMaxRetries(maxRetries);
        backOff.setInitialInterval(initialIntervalMs);
        backOff.setMultiplier(multiplier);
        backOff.setMaxInterval(maxIntervalMs);

        DefaultErrorHandler errorHandler = new DefaultErrorHandler(recoverer, backOff);
        errorHandler.addNotRetryableExceptions(JacksonException.class, IllegalArgumentException.class);
        errorHandler.setCommitRecovered(true);
        errorHandler.setRetryListeners((record, ex, deliveryAttempt) ->
                log.warn("Retrying Kafka record topic={} partition={} offset={} key={} attempt={}",
                        record.topic(), record.partition(), record.offset(), record.key(), deliveryAttempt, ex));
        return errorHandler;
    }
}
