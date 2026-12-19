package dev.agentcontext.sample.order.repo;

import dev.agentcontext.sample.order.domain.Order;

import java.util.Optional;

public interface OrderRepository {
    void save(Order order);

    Optional<Order> findById(String id);

    Optional<Order> findByIdempotencyKey(String idempotencyKey);
}
