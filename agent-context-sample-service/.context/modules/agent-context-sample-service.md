# Module `agent-context-sample-service`

Path: `.`

## Public API

### `dev.agentcontext.sample.order.OrderApplication`

public final class OrderApplication

- `public static void main(String[] args)`

### `dev.agentcontext.sample.order.OrderConfiguration`

public class OrderConfiguration

Annotations: `org.springframework.context.annotation.Configuration`

- `public OrderConfiguration()`
- `public PriceBook priceBook()`
- `public OrderRepository orderRepository()`
- `public InventoryRepository inventoryRepository()`
- `public DiscountService discountService()`
- `public TaxService taxService()`
- `public ShippingService shippingService()`
- `public PricingService pricingService(PriceBook priceBook, DiscountService discounts, TaxService taxes, ShippingService shipping)`
- `public InventoryService inventoryService(InventoryRepository inventory)`
- `public PaymentService paymentService()`
- `public RestTemplate restTemplate()`
- `public WebClient webClient()`
- `public OrderEvents orderEvents()`
- `public InventoryHttpClient inventoryHttpClient(RestTemplate restTemplate)`
- `public TaxQuoteClient taxQuoteClient(WebClient webClient)`
- `public OrderService orderService(OrderRepository orders, PricingService pricing, InventoryService inventory, PaymentService payments, OrderEvents events)`

### `dev.agentcontext.sample.order.api.OrderController`

public class OrderController

Annotations: `org.springframework.web.bind.annotation.RequestMapping(value=/orders)` `org.springframework.web.bind.annotation.RestController`

- `public OrderController(OrderService orders)`
- `public OrderResponse place(PlaceOrderRequest request)`
- `public OrderResponse get(String orderId)`
- `public OrderResponse cancel(String orderId)`

### `dev.agentcontext.sample.order.api.OrderResponse`

public record OrderResponse

- `public OrderResponse(String orderId, OrderStatus status, boolean replayed, String email, Money total, List lines, String paymentReference)`
- `public final String toString()`
- `public final boolean equals(Object o)`
- `public final int hashCode()`
- `public String orderId()`
- `public OrderStatus status()`
- `public boolean replayed()`
- `public String email()`
- `public Money total()`
- `public List lines()`
- `public String paymentReference()`
- `public static OrderResponse from(Order order, boolean replayed)`

### `dev.agentcontext.sample.order.api.PlaceOrderRequest`

public record PlaceOrderRequest

- `public PlaceOrderRequest(String idempotencyKey, String customerId, String email, CustomerTier tier, boolean taxExempt, String homeRegion, List items, String shipToRegion)`
- `public final String toString()`
- `public final boolean equals(Object o)`
- `public final int hashCode()`
- `public String idempotencyKey()`
- `public String customerId()`
- `public String email()`
- `public CustomerTier tier()`
- `public boolean taxExempt()`
- `public String homeRegion()`
- `public List items()`
- `public String shipToRegion()`

### `dev.agentcontext.sample.order.catalog.PriceBook`

public final class PriceBook

- `public PriceBook()`
- `public PriceBook(Map skus)`
- `public SkuDefinition require(String sku)`
- `public Optional find(String sku)`
- `public int size()`

### `dev.agentcontext.sample.order.catalog.SkuDefinition`

public record SkuDefinition

- `public Money unitPrice()`
- `public SkuDefinition(String sku, String name, Money unitPrice, int weightGrams, boolean hazardous)`
- `public String name()`
- `public String sku()`
- `public boolean hazardous()`
- `public final String toString()`
- `public final boolean equals(Object o)`
- `public final int hashCode()`
- `public int weightGrams()`

### `dev.agentcontext.sample.order.client.InventoryHttpClient`

public class InventoryHttpClient

Annotations: `org.springframework.stereotype.Component`

- `public InventoryHttpClient(RestTemplate rest)`
- `public String stock(String sku)`

### `dev.agentcontext.sample.order.client.PaymentClient`

public interface PaymentClient

Annotations: `org.springframework.cloud.openfeign.FeignClient(name=payment, path=/payments, url=${payment.url})`

- `public abstract String authorize(String body)`

### `dev.agentcontext.sample.order.client.TaxQuoteClient`

public class TaxQuoteClient

Annotations: `org.springframework.stereotype.Component`

- `public TaxQuoteClient(WebClient web)`
- `public String rate(String region)`

### `dev.agentcontext.sample.order.domain.CustomerSnapshot`

public class CustomerSnapshot

Annotations: `lombok.Builder` `lombok.Getter` `lombok.Setter`

- `public void setCustomerId(String customerId)`
- `public void setEmail(String email)`
- `public void setHomeRegion(String homeRegion)`
- `public void setTaxExempt(boolean taxExempt)`
- `public void setTier(CustomerTier tier)`
- `public static CustomerSnapshotBuilder builder()`
- `public String getCustomerId()`
- `public String getEmail()`
- `public CustomerTier getTier()`
- `public boolean isTaxExempt()`
- `public String getHomeRegion()`

### `dev.agentcontext.sample.order.domain.CustomerSnapshot$CustomerSnapshotBuilder`

public class CustomerSnapshotBuilder

Annotations: `lombok.Generated`

- `public CustomerSnapshot build()`
- `public CustomerSnapshotBuilder customerId(String customerId)`
- `public CustomerSnapshotBuilder email(String email)`
- `public CustomerSnapshotBuilder homeRegion(String homeRegion)`
- `public CustomerSnapshotBuilder taxExempt(boolean taxExempt)`
- `public CustomerSnapshotBuilder tier(CustomerTier tier)`
- `public String toString()`

### `dev.agentcontext.sample.order.domain.CustomerTier`

public enum CustomerTier

- `public static CustomerTier valueOf(String name)`
- `public static CustomerTier[] values()`
- `public static final CustomerTier STANDARD`
- `public static final CustomerTier SILVER`
- `public static final CustomerTier GOLD`
- `public static final CustomerTier ENTERPRISE`
- `public int discountBasisPoints()`
- `public long paymentLimitCents()`

### `dev.agentcontext.sample.order.domain.LineItem`

public record LineItem

- `public String sku()`
- `public final String toString()`
- `public final boolean equals(Object o)`
- `public final int hashCode()`
- `public int quantity()`
- `public LineItem(String sku, int quantity)`

### `dev.agentcontext.sample.order.domain.Money`

public record Money

- `public String currency()`
- `public final String toString()`
- `public final boolean equals(Object o)`
- `public final int hashCode()`
- `public long cents()`
- `public Money(long cents, String currency)`
- `public static Money zero(String currency)`
- `public static Money of(long cents, String currency)`
- `public Money plus(Money other)`
- `public Money minus(Money other)`
- `public Money timesBasisPoints(long basisPoints)`
- `public boolean isZero()`

### `dev.agentcontext.sample.order.domain.Order`

public final class Order

- `public Order(String id, String idempotencyKey, CustomerSnapshot customer, List lines, String shipToRegion, Money subtotal, Money discount, Money tax, Money shipping, Money total)`
- `public String id()`
- `public String idempotencyKey()`
- `public CustomerSnapshot customer()`
- `public List lines()`
- `public String shipToRegion()`
- `public Money subtotal()`
- `public Money discount()`
- `public Money tax()`
- `public Money shipping()`
- `public Money total()`
- `public OrderStatus status()`
- `public String paymentReference()`
- `public void markReserved()`
- `public void markAuthorized(String reference)`
- `public void markPaid()`
- `public void markFailed()`
- `public void markCancelled()`

### `dev.agentcontext.sample.order.domain.OrderException`

public class OrderException

- `public OrderException(String code, String message)`
- `public String code()`

### `dev.agentcontext.sample.order.domain.OrderLine`

public record OrderLine

- `public OrderLine(String sku, int quantity, Money unitPrice, Money lineTotal, Money discount, Money tax)`
- `public final String toString()`
- `public final boolean equals(Object o)`
- `public final int hashCode()`
- `public String sku()`
- `public int quantity()`
- `public Money unitPrice()`
- `public Money lineTotal()`
- `public Money discount()`
- `public Money tax()`
- `public Money extended()`

### `dev.agentcontext.sample.order.domain.OrderReceipt`

public record OrderReceipt

- `public Order order()`
- `public OrderReceipt(Order order, boolean replayed)`
- `public boolean replayed()`
- `public final String toString()`
- `public final boolean equals(Object o)`
- `public final int hashCode()`
- `public String orderId()`
- `public OrderStatus status()`

### `dev.agentcontext.sample.order.domain.OrderStatus`

public enum OrderStatus

- `public static OrderStatus valueOf(String name)`
- `public static OrderStatus[] values()`
- `public static final OrderStatus DRAFT`
- `public static final OrderStatus PRICED`
- `public static final OrderStatus RESERVED`
- `public static final OrderStatus AUTHORIZED`
- `public static final OrderStatus PAID`
- `public static final OrderStatus CANCELLED`
- `public static final OrderStatus FAILED`

### `dev.agentcontext.sample.order.domain.PaymentRequest`

public record PaymentRequest

- `public PaymentRequest(String idempotencyKey, String customerId, CustomerTier tier, Money amount, String shipToRegion)`
- `public final String toString()`
- `public final boolean equals(Object o)`
- `public final int hashCode()`
- `public String idempotencyKey()`
- `public String customerId()`
- `public CustomerTier tier()`
- `public Money amount()`
- `public String shipToRegion()`

### `dev.agentcontext.sample.order.domain.PaymentResult`

public record PaymentResult

- `public PaymentResult(PaymentStatus status, String reference, String reason)`
- `public PaymentStatus status()`
- `public String reason()`
- `public String reference()`
- `public final String toString()`
- `public final boolean equals(Object o)`
- `public final int hashCode()`
- `public boolean authorized()`

### `dev.agentcontext.sample.order.domain.PaymentStatus`

public enum PaymentStatus

- `public static PaymentStatus valueOf(String name)`
- `public static PaymentStatus[] values()`
- `public static final PaymentStatus AUTHORIZED`
- `public static final PaymentStatus DECLINED`
- `public static final PaymentStatus DUPLICATE`

### `dev.agentcontext.sample.order.domain.PlaceOrderCommand`

public record PlaceOrderCommand

- `public PlaceOrderCommand(String idempotencyKey, CustomerSnapshot customer, List items, String shipToRegion)`
- `public final String toString()`
- `public final boolean equals(Object o)`
- `public final int hashCode()`
- `public String idempotencyKey()`
- `public CustomerSnapshot customer()`
- `public List items()`
- `public String shipToRegion()`

### `dev.agentcontext.sample.order.domain.PriceQuote`

public record PriceQuote

- `public PriceQuote(List lines, Money subtotal, Money discount, Money tax, Money shipping, Money total)`
- `public final String toString()`
- `public final boolean equals(Object o)`
- `public final int hashCode()`
- `public List lines()`
- `public Money subtotal()`
- `public Money discount()`
- `public Money tax()`
- `public Money shipping()`
- `public Money total()`

### `dev.agentcontext.sample.order.domain.Reservation`

public record Reservation

- `public List lines()`
- `public Reservation(String idempotencyKey, List lines, boolean backordered)`
- `public String idempotencyKey()`
- `public boolean backordered()`
- `public final String toString()`
- `public final boolean equals(Object o)`
- `public final int hashCode()`

### `dev.agentcontext.sample.order.messaging.OrderCommandListener`

public class OrderCommandListener

Annotations: `org.springframework.kafka.annotation.KafkaListener(topics=orders.commands|orders.failed)` `org.springframework.stereotype.Component`

- `public OrderCommandListener()`
- `public void onCommand(String payload)`

### `dev.agentcontext.sample.order.messaging.OrderEvents`

public class OrderEvents

Annotations: `org.springframework.stereotype.Service`

- `public OrderEvents(KafkaTemplate kafka)`
- `public void publishPaid(String orderId)`
- `public void onPaid(String orderId)`

### `dev.agentcontext.sample.order.persistence.OrderEntity`

public class OrderEntity

Annotations: `jakarta.persistence.Entity` `jakarta.persistence.Table(name=orders)`

- `public OrderEntity()`
- `public String getId()`
- `public void setId(String id)`
- `public String getIdempotencyKey()`
- `public void setIdempotencyKey(String idempotencyKey)`
- `public String getStatus()`
- `public void setStatus(String status)`
- `public long getTotalCents()`
- `public void setTotalCents(long totalCents)`

### `dev.agentcontext.sample.order.persistence.OrderJpaRepository`

public interface OrderJpaRepository

- `public abstract OrderEntity findByIdempotencyKey(String idempotencyKey)`

### `dev.agentcontext.sample.order.repo.InMemoryInventoryRepository`

public final class InMemoryInventoryRepository

- `public InMemoryInventoryRepository()`
- `public OptionalInt available(String sku)`
- `public void put(String sku, int quantity)`
- `public boolean tryDecrement(String sku, int quantity)`
- `public void increment(String sku, int quantity)`

### `dev.agentcontext.sample.order.repo.InMemoryOrderRepository`

public final class InMemoryOrderRepository

- `public InMemoryOrderRepository()`
- `public void save(Order order)`
- `public Optional findById(String id)`
- `public Optional findByIdempotencyKey(String idempotencyKey)`

### `dev.agentcontext.sample.order.repo.InventoryRepository`

public interface InventoryRepository

- `public abstract OptionalInt available(String sku)`
- `public abstract void put(String sku, int onHand)`
- `public abstract boolean tryDecrement(String sku, int quantity)`
- `public abstract void increment(String sku, int quantity)`

### `dev.agentcontext.sample.order.repo.OrderRepository`

public interface OrderRepository

- `public abstract void save(Order order)`
- `public abstract Optional findById(String id)`
- `public abstract Optional findByIdempotencyKey(String idempotencyKey)`

### `dev.agentcontext.sample.order.service.DiscountService`

public interface DiscountService

- `public abstract Money discount(CustomerSnapshot customer, List items, Money subtotal)`

### `dev.agentcontext.sample.order.service.DiscountServiceImpl`

public class DiscountServiceImpl

Annotations: `org.springframework.stereotype.Service`

- `public DiscountServiceImpl()`
- `public Money discount(CustomerSnapshot customer, List items, Money subtotal)`

### `dev.agentcontext.sample.order.service.InventoryService`

public interface InventoryService

- `public abstract Reservation reserve(String idempotencyKey, List items)`
- `public abstract void release(Reservation reservation)`

### `dev.agentcontext.sample.order.service.InventoryServiceImpl`

public class InventoryServiceImpl

Annotations: `org.springframework.stereotype.Service`

- `public InventoryServiceImpl(InventoryRepository inventory)`
- `public Reservation reserve(String idempotencyKey, List items)`
- `public void release(Reservation reservation)`

### `dev.agentcontext.sample.order.service.OrderService`

public interface OrderService

- `public abstract OrderReceipt place(PlaceOrderCommand command)`
- `public abstract Order get(String orderId)`
- `public abstract Order cancel(String orderId)`

### `dev.agentcontext.sample.order.service.OrderServiceImpl`

public class OrderServiceImpl

Annotations: `org.springframework.stereotype.Service`

- `public OrderServiceImpl(OrderRepository orders, PricingService pricing, InventoryService inventory, PaymentService payments)`
- `public OrderServiceImpl(OrderRepository orders, PricingService pricing, InventoryService inventory, PaymentService payments, OrderEvents events)`
- `public OrderReceipt place(PlaceOrderCommand command)`
- `public Order get(String orderId)`
- `public Order cancel(String orderId)`

### `dev.agentcontext.sample.order.service.PaymentService`

public interface PaymentService

- `public abstract PaymentResult authorize(PaymentRequest request)`

### `dev.agentcontext.sample.order.service.PaymentServiceImpl`

public class PaymentServiceImpl

Annotations: `org.springframework.stereotype.Service`

- `public PaymentServiceImpl()`
- `public PaymentResult authorize(PaymentRequest request)`

### `dev.agentcontext.sample.order.service.PricingService`

public interface PricingService

- `public abstract PriceQuote price(CustomerSnapshot customer, List items, String shipToRegion)`

### `dev.agentcontext.sample.order.service.PricingServiceImpl`

public class PricingServiceImpl

Annotations: `org.springframework.stereotype.Service`

- `public PricingServiceImpl(PriceBook priceBook, DiscountService discounts, TaxService taxes, ShippingService shipping)`
- `public PriceQuote price(CustomerSnapshot customer, List items, String shipToRegion)`

### `dev.agentcontext.sample.order.service.ShippingService`

public interface ShippingService

- `public abstract Money quote(String shipToRegion, List items, List definitions)`

### `dev.agentcontext.sample.order.service.ShippingServiceImpl`

public class ShippingServiceImpl

Annotations: `org.springframework.stereotype.Service`

- `public ShippingServiceImpl()`
- `public Money quote(String shipToRegion, List items, List definitions)`

### `dev.agentcontext.sample.order.service.TaxService`

public interface TaxService

- `public abstract Money tax(CustomerSnapshot customer, String shipToRegion, Money taxable)`

### `dev.agentcontext.sample.order.service.TaxServiceImpl`

public class TaxServiceImpl

Annotations: `org.springframework.stereotype.Service`

- `public TaxServiceImpl()`
- `public Money tax(CustomerSnapshot customer, String shipToRegion, Money taxable)`

## Internal dependencies

None.

## External dependencies

### Declared

- `dev.agentcontext:agent-context-core`
- `jakarta.persistence:jakarta.persistence-api`
- `org.junit.jupiter:junit-jupiter`
- `org.projectlombok:lombok`
- `org.springframework.cloud:spring-cloud-openfeign-core`
- `org.springframework.data:spring-data-jpa`
- `org.springframework.kafka:spring-kafka`
- `org.springframework:spring-context`
- `org.springframework:spring-web`
- `org.springframework:spring-webflux`

### Referenced packages

- `dev.agentcontext.build`
- `jakarta.persistence`
- `lombok`
- `org.junit.jupiter`
- `org.springframework.cloud`
- `org.springframework.context`
- `org.springframework.data`
- `org.springframework.kafka`
- `org.springframework.stereotype`
- `org.springframework.web`

## Interface implementations

- `dev.agentcontext.sample.order.persistence.OrderJpaRepository` implements `org.springframework.data.jpa.repository.JpaRepository`
- `dev.agentcontext.sample.order.repo.InMemoryInventoryRepository` implements `dev.agentcontext.sample.order.repo.InventoryRepository`
- `dev.agentcontext.sample.order.repo.InMemoryOrderRepository` implements `dev.agentcontext.sample.order.repo.OrderRepository`
- `dev.agentcontext.sample.order.service.DiscountServiceImpl` implements `dev.agentcontext.sample.order.service.DiscountService`
- `dev.agentcontext.sample.order.service.InventoryServiceImpl` implements `dev.agentcontext.sample.order.service.InventoryService`
- `dev.agentcontext.sample.order.service.OrderServiceImpl` implements `dev.agentcontext.sample.order.service.OrderService`
- `dev.agentcontext.sample.order.service.PaymentServiceImpl` implements `dev.agentcontext.sample.order.service.PaymentService`
- `dev.agentcontext.sample.order.service.PricingServiceImpl` implements `dev.agentcontext.sample.order.service.PricingService`
- `dev.agentcontext.sample.order.service.ShippingServiceImpl` implements `dev.agentcontext.sample.order.service.ShippingService`
- `dev.agentcontext.sample.order.service.TaxServiceImpl` implements `dev.agentcontext.sample.order.service.TaxService`

## Framework

### Endpoints

- `GET /orders/{orderId}`
- `GET http://inventory/stock/{sku}`
- `GET http://tax/rates/{region}`
- `POST /orders/{orderId}/cancel`
- `POST /orders`
- `POST /payments/authorizations`

### HTTP clients

- `FeignClient payment url=${payment.url} path=/payments`

### Messaging

- `dev.agentcontext.sample.order.messaging.OrderCommandListener.onCommand` consumes `orders.commands`
- `dev.agentcontext.sample.order.messaging.OrderCommandListener.onCommand` consumes `orders.failed`
- `dev.agentcontext.sample.order.messaging.OrderEvents.onPaid` consumes `orders.paid`
- `dev.agentcontext.sample.order.messaging.OrderEvents.publishPaid` produces `orders.paid`

### Persistence

- `dev.agentcontext.sample.order.persistence.OrderEntity` table `orders`
- `dev.agentcontext.sample.order.persistence.OrderJpaRepository` entity `OrderEntity`

### Wiring

- `dev.agentcontext.sample.order.OrderConfiguration` wires `dev.agentcontext.sample.order.catalog.PriceBook` `dev.agentcontext.sample.order.client.InventoryHttpClient` `dev.agentcontext.sample.order.client.TaxQuoteClient` `dev.agentcontext.sample.order.messaging.OrderEvents` `dev.agentcontext.sample.order.repo.InventoryRepository` `dev.agentcontext.sample.order.repo.OrderRepository` `dev.agentcontext.sample.order.service.DiscountService` `dev.agentcontext.sample.order.service.InventoryService` `dev.agentcontext.sample.order.service.OrderService` `dev.agentcontext.sample.order.service.PaymentService` `dev.agentcontext.sample.order.service.PricingService` `dev.agentcontext.sample.order.service.ShippingService` `dev.agentcontext.sample.order.service.TaxService` `org.springframework.web.client.RestTemplate` `org.springframework.web.reactive.function.client.WebClient`
- `dev.agentcontext.sample.order.api.OrderController` wires `dev.agentcontext.sample.order.service.OrderService`
- `dev.agentcontext.sample.order.client.InventoryHttpClient` wires `org.springframework.web.client.RestTemplate`
- `dev.agentcontext.sample.order.client.TaxQuoteClient` wires `org.springframework.web.reactive.function.client.WebClient`
- `dev.agentcontext.sample.order.messaging.OrderEvents` wires `org.springframework.kafka.core.KafkaTemplate`
- `dev.agentcontext.sample.order.service.InventoryServiceImpl` wires `dev.agentcontext.sample.order.repo.InventoryRepository`
- `dev.agentcontext.sample.order.service.OrderServiceImpl` wires `dev.agentcontext.sample.order.messaging.OrderEvents` `dev.agentcontext.sample.order.repo.OrderRepository` `dev.agentcontext.sample.order.service.InventoryService` `dev.agentcontext.sample.order.service.PaymentService` `dev.agentcontext.sample.order.service.PricingService`
- `dev.agentcontext.sample.order.service.PricingServiceImpl` wires `dev.agentcontext.sample.order.catalog.PriceBook` `dev.agentcontext.sample.order.service.DiscountService` `dev.agentcontext.sample.order.service.ShippingService` `dev.agentcontext.sample.order.service.TaxService`

## Key types

| Type | Kind | Methods |
| --- | --- | ---: |
| `dev.agentcontext.sample.order.OrderApplication` | class | 2 |
| `dev.agentcontext.sample.order.OrderConfiguration` | class | 16 |
| `dev.agentcontext.sample.order.OrderGraphEndToEndTest` | class | 3 |
| `dev.agentcontext.sample.order.api.OrderController` | class | 4 |
| `dev.agentcontext.sample.order.api.OrderResponse` | record | 12 |
| `dev.agentcontext.sample.order.api.PlaceOrderRequest` | record | 12 |
| `dev.agentcontext.sample.order.catalog.PriceBook` | class | 7 |
| `dev.agentcontext.sample.order.catalog.SkuDefinition` | record | 9 |
| `dev.agentcontext.sample.order.client.InventoryHttpClient` | class | 2 |
| `dev.agentcontext.sample.order.client.PaymentClient` | interface | 1 |
| `dev.agentcontext.sample.order.client.TaxQuoteClient` | class | 2 |
| `dev.agentcontext.sample.order.domain.CustomerSnapshot` | class | 12 |
| `dev.agentcontext.sample.order.domain.CustomerSnapshot$CustomerSnapshotBuilder` | class | 8 |
| `dev.agentcontext.sample.order.domain.CustomerTier` | enum | 6 |
| `dev.agentcontext.sample.order.domain.LineItem` | record | 6 |
| `dev.agentcontext.sample.order.domain.Money` | record | 13 |
| `dev.agentcontext.sample.order.domain.Order` | class | 19 |
| `dev.agentcontext.sample.order.domain.OrderException` | class | 2 |
| `dev.agentcontext.sample.order.domain.OrderLine` | record | 11 |
| `dev.agentcontext.sample.order.domain.OrderReceipt` | record | 8 |
| `dev.agentcontext.sample.order.domain.OrderStatus` | enum | 3 |
| `dev.agentcontext.sample.order.domain.PaymentRequest` | record | 9 |
| `dev.agentcontext.sample.order.domain.PaymentResult` | record | 8 |
| `dev.agentcontext.sample.order.domain.PaymentStatus` | enum | 3 |
| `dev.agentcontext.sample.order.domain.PlaceOrderCommand` | record | 8 |
| `dev.agentcontext.sample.order.domain.PriceQuote` | record | 10 |
| `dev.agentcontext.sample.order.domain.Reservation` | record | 7 |
| `dev.agentcontext.sample.order.messaging.OrderCommandListener` | class | 2 |
| `dev.agentcontext.sample.order.messaging.OrderEvents` | class | 3 |
| `dev.agentcontext.sample.order.persistence.OrderEntity` | class | 9 |
| `dev.agentcontext.sample.order.persistence.OrderJpaRepository` | interface | 1 |
| `dev.agentcontext.sample.order.repo.InMemoryInventoryRepository` | class | 6 |
| `dev.agentcontext.sample.order.repo.InMemoryOrderRepository` | class | 4 |
| `dev.agentcontext.sample.order.repo.InventoryRepository` | interface | 4 |
| `dev.agentcontext.sample.order.repo.OrderRepository` | interface | 3 |
| `dev.agentcontext.sample.order.service.DiscountService` | interface | 1 |
| `dev.agentcontext.sample.order.service.DiscountServiceImpl` | class | 5 |
| `dev.agentcontext.sample.order.service.InventoryService` | interface | 2 |
| `dev.agentcontext.sample.order.service.InventoryServiceImpl` | class | 4 |
| `dev.agentcontext.sample.order.service.OrderService` | interface | 3 |
| `dev.agentcontext.sample.order.service.OrderServiceImpl` | class | 7 |
| `dev.agentcontext.sample.order.service.OrderServiceTest` | class | 6 |
| `dev.agentcontext.sample.order.service.PaymentService` | interface | 1 |
| `dev.agentcontext.sample.order.service.PaymentServiceImpl` | class | 3 |
| `dev.agentcontext.sample.order.service.PricingService` | interface | 1 |
| `dev.agentcontext.sample.order.service.PricingServiceImpl` | class | 3 |
| `dev.agentcontext.sample.order.service.PricingServiceTest` | class | 3 |
| `dev.agentcontext.sample.order.service.ShippingService` | interface | 1 |
| `dev.agentcontext.sample.order.service.ShippingServiceImpl` | class | 2 |
| `dev.agentcontext.sample.order.service.TaxService` | interface | 1 |
| `dev.agentcontext.sample.order.service.TaxServiceImpl` | class | 2 |
