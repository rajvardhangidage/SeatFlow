package com.seatflow.payment;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;

/** Tiny helpers to put messages on a topic and read a whole topic back, for assertions. */
final class KafkaTestSupport {

    private KafkaTestSupport() {
    }

    /** Sends one message with an event-id header, like OutboxPublisher does. Returns the event id. */
    static String send(String bootstrap, String topic, String key, String payload, String eventId) {
        return send(bootstrap, topic, key, payload, eventId, null);
    }

    /** Same, with a W3C traceparent header, as a traced producer in another service would send it. */
    static String send(String bootstrap, String topic, String key, String payload, String eventId,
                       String traceParent) {
        try (KafkaProducer<String, String> producer = new KafkaProducer<>(Map.<String, Object>of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrap,
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class))) {
            ProducerRecord<String, String> record = new ProducerRecord<>(topic, key, payload);
            if (eventId != null) {
                record.headers().add("event-id", eventId.getBytes(StandardCharsets.UTF_8));
            }
            if (traceParent != null) {
                record.headers().add("traceparent", traceParent.getBytes(StandardCharsets.UTF_8));
            }
            producer.send(record);
            producer.flush();
        }
        return eventId;
    }

    static String send(String bootstrap, String topic, String key, String payload) {
        return send(bootstrap, topic, key, payload, UUID.randomUUID().toString());
    }

    /** Everything on the topic from the beginning (waits a few seconds for stragglers). */
    static List<ConsumerRecord<String, String>> readAll(String bootstrap, String topic) {
        List<ConsumerRecord<String, String>> all = new ArrayList<>();
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(Map.<String, Object>of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrap,
                ConsumerConfig.GROUP_ID_CONFIG, "test-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class))) {
            consumer.subscribe(List.of(topic));
            long deadline = System.currentTimeMillis() + 4000;
            while (System.currentTimeMillis() < deadline) {
                ConsumerRecords<String, String> polled = consumer.poll(Duration.ofMillis(500));
                polled.forEach(all::add);
            }
        }
        return all;
    }
}
