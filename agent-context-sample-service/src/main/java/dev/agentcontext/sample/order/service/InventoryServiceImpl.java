package dev.agentcontext.sample.order.service;

import dev.agentcontext.sample.order.domain.LineItem;
import dev.agentcontext.sample.order.domain.OrderException;
import dev.agentcontext.sample.order.domain.Reservation;
import dev.agentcontext.sample.order.repo.InventoryRepository;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

@Service
public class InventoryServiceImpl implements InventoryService {
    private final InventoryRepository inventory;
    private final ConcurrentMap<String, Reservation> held = new ConcurrentHashMap<>();

    public InventoryServiceImpl(InventoryRepository inventory) {
        this.inventory = inventory;
    }

    @Override
    public Reservation reserve(String idempotencyKey, List<LineItem> items) {
        Reservation existing = held.get(idempotencyKey);
        if (existing != null) {
            return existing;
        }
        List<LineItem> taken = new ArrayList<>();
        try {
            for (LineItem item : items) {
                OptionalInt available = inventory.available(item.sku());
                if (available.isEmpty()) {
                    throw new OrderException("unknown-sku", "no stock record for " + item.sku());
                }
                if (!inventory.tryDecrement(item.sku(), item.quantity())) {
                    throw new OrderException("out-of-stock", item.sku() + " has " + available.getAsInt() + " on hand");
                }
                taken.add(item);
            }
        } catch (RuntimeException exception) {
            restore(taken);
            throw exception;
        }
        Reservation reservation = new Reservation(idempotencyKey, List.copyOf(taken), false);
        Reservation winner = held.putIfAbsent(idempotencyKey, reservation);
        if (winner != null) {
            restore(taken);
            return winner;
        }
        return reservation;
    }

    @Override
    public void release(Reservation reservation) {
        if (reservation == null) {
            return;
        }
        held.remove(reservation.idempotencyKey(), reservation);
        restore(reservation.lines());
    }

    private void restore(List<LineItem> lines) {
        for (LineItem line : lines) {
            inventory.increment(line.sku(), line.quantity());
        }
    }
}
