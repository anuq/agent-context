package dev.agentcontext.sample.order.domain;

import java.util.List;

public record PlaceOrderCommand(
        String idempotencyKey,
        CustomerSnapshot customer,
        List<LineItem> items,
        String shipToRegion
) {
}
