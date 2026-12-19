package dev.agentcontext.sample.order.api;

import dev.agentcontext.sample.order.domain.CustomerTier;
import dev.agentcontext.sample.order.domain.LineItem;

import java.util.List;

public record PlaceOrderRequest(
        String idempotencyKey,
        String customerId,
        String email,
        CustomerTier tier,
        boolean taxExempt,
        String homeRegion,
        List<LineItem> items,
        String shipToRegion
) {
}
