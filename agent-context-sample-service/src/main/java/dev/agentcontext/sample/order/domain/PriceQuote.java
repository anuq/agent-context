package dev.agentcontext.sample.order.domain;

import java.util.List;

public record PriceQuote(
        List<OrderLine> lines,
        Money subtotal,
        Money discount,
        Money tax,
        Money shipping,
        Money total
) {
}
