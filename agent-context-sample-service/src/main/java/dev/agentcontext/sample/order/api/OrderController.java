package dev.agentcontext.sample.order.api;

import dev.agentcontext.sample.order.domain.CustomerSnapshot;
import dev.agentcontext.sample.order.domain.Order;
import dev.agentcontext.sample.order.domain.OrderReceipt;
import dev.agentcontext.sample.order.domain.PlaceOrderCommand;
import dev.agentcontext.sample.order.service.OrderService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/orders")
public class OrderController {
    private final OrderService orders;

    public OrderController(OrderService orders) {
        this.orders = orders;
    }

    @PostMapping
    public OrderResponse place(@RequestBody PlaceOrderRequest request) {
        CustomerSnapshot customer = CustomerSnapshot.builder()
                .customerId(request.customerId())
                .email(request.email())
                .tier(request.tier())
                .taxExempt(request.taxExempt())
                .homeRegion(request.homeRegion())
                .build();
        OrderReceipt receipt = orders.place(new PlaceOrderCommand(
                request.idempotencyKey(),
                customer,
                request.items(),
                request.shipToRegion()
        ));
        return OrderResponse.from(receipt.order(), receipt.replayed());
    }

    @GetMapping("/{orderId}")
    public OrderResponse get(@PathVariable String orderId) {
        Order order = orders.get(orderId);
        return OrderResponse.from(order, false);
    }

    @PostMapping("/{orderId}/cancel")
    public OrderResponse cancel(@PathVariable String orderId) {
        return OrderResponse.from(orders.cancel(orderId), false);
    }
}
