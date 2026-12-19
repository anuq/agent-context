package dev.agentcontext.sample.order.messaging;

import org.springframework.kafka.annotation.KafkaHandler;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
@KafkaListener(topics = {"orders.commands", "orders.failed"})
public class OrderCommandListener {
    @KafkaHandler
    public void onCommand(String payload) {
        if (payload == null || payload.isBlank()) {
            return;
        }
    }
}
