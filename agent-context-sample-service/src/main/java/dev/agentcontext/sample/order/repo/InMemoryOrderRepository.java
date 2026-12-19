package dev.agentcontext.sample.order.repo;

import dev.agentcontext.sample.order.domain.Order;

import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

public final class InMemoryOrderRepository implements OrderRepository {
    private final ConcurrentMap<String, Order> byId = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, String> idByKey = new ConcurrentHashMap<>();

    @Override
    public void save(Order order) {
        byId.put(order.id(), order);
        idByKey.put(order.idempotencyKey(), order.id());
    }

    @Override
    public Optional<Order> findById(String id) {
        return Optional.ofNullable(byId.get(id));
    }

    @Override
    public Optional<Order> findByIdempotencyKey(String idempotencyKey) {
        String id = idByKey.get(idempotencyKey);
        if (id == null) {
            return Optional.empty();
        }
        return findById(id);
    }
}
