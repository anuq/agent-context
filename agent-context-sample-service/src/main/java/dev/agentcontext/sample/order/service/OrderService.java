package dev.agentcontext.sample.order.service;

import dev.agentcontext.sample.order.domain.Order;
import dev.agentcontext.sample.order.domain.OrderReceipt;
import dev.agentcontext.sample.order.domain.PlaceOrderCommand;

public interface OrderService {
    OrderReceipt place(PlaceOrderCommand command);

    Order get(String orderId);

    Order cancel(String orderId);
}
