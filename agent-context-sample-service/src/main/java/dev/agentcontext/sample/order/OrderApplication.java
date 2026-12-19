package dev.agentcontext.sample.order;

import dev.agentcontext.sample.order.service.OrderService;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

public final class OrderApplication {
    private OrderApplication() {
    }

    public static void main(String[] args) {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext(OrderConfiguration.class)) {
            OrderService orders = context.getBean(OrderService.class);
            System.out.println("order service ready: " + orders.getClass().getSimpleName());
        }
    }
}
