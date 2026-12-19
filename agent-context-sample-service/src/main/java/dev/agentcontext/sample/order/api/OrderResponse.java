package dev.agentcontext.sample.order.api;

import dev.agentcontext.sample.order.domain.Money;
import dev.agentcontext.sample.order.domain.Order;
import dev.agentcontext.sample.order.domain.OrderLine;
import dev.agentcontext.sample.order.domain.OrderStatus;

import java.util.List;

public record OrderResponse(
        String orderId,
        OrderStatus status,
        boolean replayed,
        String email,
        Money total,
        List<OrderLine> lines,
        String paymentReference
) {
    public static OrderResponse from(Order order, boolean replayed) {
        return new OrderResponse(
                order.id(),
                order.status(),
                replayed,
                order.customer().getEmail(),
                order.total(),
                order.lines(),
                order.paymentReference()
        );
    }
}
