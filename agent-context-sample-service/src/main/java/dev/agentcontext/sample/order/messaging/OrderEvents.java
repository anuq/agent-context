package dev.agentcontext.sample.order.messaging;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

@Service
public class OrderEvents {
    private final KafkaTemplate<String, String> kafka;

    public OrderEvents(KafkaTemplate<String, String> kafka) {
        this.kafka = kafka;
    }

    public void publishPaid(String orderId) {
        if (kafka != null && orderId != null) {
            kafka.send("orders.paid", orderId);
        }
    }

    @KafkaListener(topics = "orders.paid")
    public void onPaid(String orderId) {
        if (orderId == null || orderId.isBlank()) {
            return;
        }
    }
}
