package dev.agentcontext.sample.order;

import dev.agentcontext.sample.order.catalog.PriceBook;
import dev.agentcontext.sample.order.client.InventoryHttpClient;
import dev.agentcontext.sample.order.client.TaxQuoteClient;
import dev.agentcontext.sample.order.messaging.OrderEvents;
import dev.agentcontext.sample.order.repo.InMemoryInventoryRepository;
import dev.agentcontext.sample.order.repo.InMemoryOrderRepository;
import dev.agentcontext.sample.order.repo.InventoryRepository;
import dev.agentcontext.sample.order.repo.OrderRepository;
import dev.agentcontext.sample.order.service.DiscountService;
import dev.agentcontext.sample.order.service.DiscountServiceImpl;
import dev.agentcontext.sample.order.service.InventoryService;
import dev.agentcontext.sample.order.service.InventoryServiceImpl;
import dev.agentcontext.sample.order.service.OrderService;
import dev.agentcontext.sample.order.service.OrderServiceImpl;
import dev.agentcontext.sample.order.service.PaymentService;
import dev.agentcontext.sample.order.service.PaymentServiceImpl;
import dev.agentcontext.sample.order.service.PricingService;
import dev.agentcontext.sample.order.service.PricingServiceImpl;
import dev.agentcontext.sample.order.service.ShippingService;
import dev.agentcontext.sample.order.service.ShippingServiceImpl;
import dev.agentcontext.sample.order.service.TaxService;
import dev.agentcontext.sample.order.service.TaxServiceImpl;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.reactive.function.client.WebClient;

@Configuration
public class OrderConfiguration {
    @Bean
    public PriceBook priceBook() {
        return new PriceBook();
    }

    @Bean
    public OrderRepository orderRepository() {
        return new InMemoryOrderRepository();
    }

    @Bean
    public InventoryRepository inventoryRepository() {
        return new InMemoryInventoryRepository();
    }

    @Bean
    public DiscountService discountService() {
        return new DiscountServiceImpl();
    }

    @Bean
    public TaxService taxService() {
        return new TaxServiceImpl();
    }

    @Bean
    public ShippingService shippingService() {
        return new ShippingServiceImpl();
    }

    @Bean
    public PricingService pricingService(
            PriceBook priceBook,
            DiscountService discounts,
            TaxService taxes,
            ShippingService shipping
    ) {
        return new PricingServiceImpl(priceBook, discounts, taxes, shipping);
    }

    @Bean
    public InventoryService inventoryService(InventoryRepository inventory) {
        return new InventoryServiceImpl(inventory);
    }

    @Bean
    public PaymentService paymentService() {
        return new PaymentServiceImpl();
    }

    @Bean
    public RestTemplate restTemplate() {
        return new RestTemplate();
    }

    @Bean
    public WebClient webClient() {
        return WebClient.builder().build();
    }

    @Bean
    public OrderEvents orderEvents() {
        return new OrderEvents(null);
    }

    @Bean
    public InventoryHttpClient inventoryHttpClient(RestTemplate restTemplate) {
        return new InventoryHttpClient(restTemplate);
    }

    @Bean
    public TaxQuoteClient taxQuoteClient(WebClient webClient) {
        return new TaxQuoteClient(webClient);
    }

    @Bean
    public OrderService orderService(
            OrderRepository orders,
            PricingService pricing,
            InventoryService inventory,
            PaymentService payments,
            OrderEvents events
    ) {
        return new OrderServiceImpl(orders, pricing, inventory, payments, events);
    }
}
