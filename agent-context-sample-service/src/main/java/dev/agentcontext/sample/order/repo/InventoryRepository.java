package dev.agentcontext.sample.order.repo;

import java.util.OptionalInt;

public interface InventoryRepository {
    OptionalInt available(String sku);

    void put(String sku, int onHand);

    boolean tryDecrement(String sku, int quantity);

    void increment(String sku, int quantity);
}
