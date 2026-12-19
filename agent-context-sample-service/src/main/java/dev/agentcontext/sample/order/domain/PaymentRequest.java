package dev.agentcontext.sample.order.domain;

public record PaymentRequest(
        String idempotencyKey,
        String customerId,
        CustomerTier tier,
        Money amount,
        String shipToRegion
) {
}
