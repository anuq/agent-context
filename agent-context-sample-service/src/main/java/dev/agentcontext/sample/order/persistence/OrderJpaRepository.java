package dev.agentcontext.sample.order.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

public interface OrderJpaRepository extends JpaRepository<OrderEntity, String> {
    OrderEntity findByIdempotencyKey(String idempotencyKey);
}
