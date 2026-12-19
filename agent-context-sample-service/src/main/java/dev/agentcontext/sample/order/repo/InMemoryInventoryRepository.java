package dev.agentcontext.sample.order.repo;

import java.util.OptionalInt;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicInteger;

public final class InMemoryInventoryRepository implements InventoryRepository {
    private final ConcurrentMap<String, AtomicInteger> onHand = new ConcurrentHashMap<>();

    public InMemoryInventoryRepository() {
        seed();
    }

    @Override
    public OptionalInt available(String sku) {
        AtomicInteger stock = onHand.get(sku);
        return stock == null ? OptionalInt.empty() : OptionalInt.of(stock.get());
    }

    @Override
    public void put(String sku, int quantity) {
        onHand.put(sku, new AtomicInteger(quantity));
    }

    @Override
    public boolean tryDecrement(String sku, int quantity) {
        AtomicInteger stock = onHand.get(sku);
        if (stock == null) {
            return false;
        }
        while (true) {
            int current = stock.get();
            if (current < quantity) {
                return false;
            }
            if (stock.compareAndSet(current, current - quantity)) {
                return true;
            }
        }
    }

    @Override
    public void increment(String sku, int quantity) {
        onHand.computeIfAbsent(sku, ignored -> new AtomicInteger()).addAndGet(quantity);
    }

    private void seed() {
        put("CAB-USB-C", 400);
        put("CAB-HDMI", 220);
        put("ADP-65W", 80);
        put("ADP-100W", 40);
        put("HUB-4PORT", 60);
        put("HUB-7PORT", 30);
        put("KBD-MECH", 25);
        put("MSE-WL", 90);
        put("MON-24", 12);
        put("MON-27", 8);
        put("STD-LAPTOP", 40);
        put("DSK-MAT", 70);
        put("HD-1TB", 50);
        put("HD-2TB", 20);
        put("RAM-16", 35);
        put("RAM-32", 18);
        put("CAM-1080", 22);
        put("MIC-USB", 16);
        put("SPK-BT", 28);
        put("BAT-PACK", 10);
        put("CLN-KIT", 100);
        put("CASE-13", 45);
        put("CASE-15", 45);
        put("DOCK-TB", 6);
        put("PEN-STYLUS", 14);
    }
}
