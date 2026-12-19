package dev.agentcontext.sample.order.domain;

import java.util.List;

public record Reservation(String idempotencyKey, List<LineItem> lines, boolean backordered) {
}
