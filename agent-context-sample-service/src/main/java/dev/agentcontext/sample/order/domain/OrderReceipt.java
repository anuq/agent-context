package dev.agentcontext.sample.order.domain;

public record OrderReceipt(Order order, boolean replayed) {
    public String orderId() {
        return order.id();
    }

    public OrderStatus status() {
        return order.status();
    }
}
