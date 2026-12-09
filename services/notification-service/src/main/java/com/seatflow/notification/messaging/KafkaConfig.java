package com.seatflow.notification.messaging;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.ExponentialBackOffWithMaxRetries;
import org.apache.kafka.clients.admin.NewTopic;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.apache.kafka.common.TopicPartition;
import tools.jackson.core.JacksonException;

/**
 * Failure handling for consumers: a failing message is retried a few times with a growing pause,
 * then moved to "<topic>.DLT" (the dead-letter topic) so one bad message cannot block the rest.
 */
@Configuration
public class KafkaConfig {

    @Bean
    DefaultErrorHandler kafkaErrorHandler(KafkaTemplate<String, String> template, MeterRegistry meters,
                                          @Value("${messaging.retry.max-retries:3}") int maxRetries,
                                          @Value("${messaging.retry.initial-interval-ms:500}") long initialMs) {
        ExponentialBackOffWithMaxRetries backOff = new ExponentialBackOffWithMaxRetries(maxRetries);
        backOff.setInitialInterval(initialMs);
        backOff.setMultiplier(2.0);
        backOff.setMaxInterval(10_000);
        // Name the dead-letter topic ourselves: the library default changed between versions
        // ("<topic>.DLT" before spring-kafka 4, "<topic>-dlt" since), and the topics created below use ".DLT".
        // Partition -1 lets Kafka choose, so this keeps working if the source topic gets more partitions.
        // Each message moved there is counted: seatflow_dlt_messages_total{topic="<original topic>"}.
        // Topic names are a fixed list, so the label stays small.
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(template, (record, ex) -> {
            Counter.builder("seatflow.dlt.messages").description("Messages moved to a dead-letter topic")
                    .tag("topic", record.topic()).register(meters).increment();
            return new TopicPartition(record.topic() + ".DLT", -1);
        });
        DefaultErrorHandler handler = new DefaultErrorHandler(recoverer, backOff);
        // Waiting will not fix a message that cannot be read.
        handler.addNotRetryableExceptions(IllegalArgumentException.class, JacksonException.class);
        return handler;
    }

    /** Creates the topics (and their dead-letter twins) at startup if they do not exist yet. */
    @Bean
    KafkaAdmin.NewTopics seatflowTopics() {
        NewTopic[] topics = Topics.ALL.stream()
                .flatMap(t -> java.util.stream.Stream.of(t, t + ".DLT"))
                .map(name -> TopicBuilder.name(name).partitions(1).replicas(1).build())
                .toArray(NewTopic[]::new);
        return new KafkaAdmin.NewTopics(topics);
    }
}
