package dev.agentcontext.sample.order.service;

import dev.agentcontext.sample.order.domain.LineItem;
import dev.agentcontext.sample.order.domain.Reservation;

import java.util.List;

public interface InventoryService {
    Reservation reserve(String idempotencyKey, List<LineItem> items);

    void release(Reservation reservation);
}
