package com.toefly.common.events;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.Map;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;

class ConsumerGroupProtocolTest {

    @Test
    @DisplayName("consumers use the KIP-848 group protocol by default (ADR-0034)")
    void consumerProtocolByDefault() {
        DefaultKafkaConsumerFactory<Object, Object> factory = new DefaultKafkaConsumerFactory<>(new HashMap<>());

        new ToeflyKafkaAutoConfiguration().toeflyConsumerGroupProtocol().customize(factory);

        assertThat(factory.getConfigurationProperties())
                .containsEntry(ConsumerConfig.GROUP_PROTOCOL_CONFIG, "consumer");
    }

    @Test
    @DisplayName("a service that sets group.protocol keeps its value")
    void serviceValueWins() {
        DefaultKafkaConsumerFactory<Object, Object> factory = new DefaultKafkaConsumerFactory<>(
                new HashMap<>(Map.of(ConsumerConfig.GROUP_PROTOCOL_CONFIG, "classic")));

        new ToeflyKafkaAutoConfiguration().toeflyConsumerGroupProtocol().customize(factory);

        assertThat(factory.getConfigurationProperties()).containsEntry(ConsumerConfig.GROUP_PROTOCOL_CONFIG, "classic");
    }
}
