# Repository map

Encoding: o200k_base (jtokkit). Budget: 2048. Context tokens served: 2047.

## module `agent-context-sample-service`

### `src/main/java/dev/agentcontext/sample/order/OrderApplication.java`

- public final class OrderApplication

### `src/main/java/dev/agentcontext/sample/order/OrderConfiguration.java`

- public class OrderConfiguration @Configuration

### `src/main/java/dev/agentcontext/sample/order/api/OrderController.java`

- public class OrderController @RequestMapping(value=/orders) @RestController

### `src/main/java/dev/agentcontext/sample/order/api/OrderResponse.java`

- public record OrderResponse
  - public OrderResponse(String orderId, OrderStatus status, boolean replayed, String email, Money total, List lines, String paymentReference)
  - public static OrderResponse from(Order order, boolean replayed)

### `src/main/java/dev/agentcontext/sample/order/api/PlaceOrderRequest.java`

- public record PlaceOrderRequest

### `src/main/java/dev/agentcontext/sample/order/catalog/PriceBook.java`

- public final class PriceBook
  - public PriceBook()
  - public PriceBook(Map skus)

### `src/main/java/dev/agentcontext/sample/order/catalog/SkuDefinition.java`

- public record SkuDefinition
  - public Money unitPrice()
  - public SkuDefinition(String sku, String name, Money unitPrice, int weightGrams, boolean hazardous)
  - public boolean hazardous()
  - public int weightGrams()

### `src/main/java/dev/agentcontext/sample/order/client/InventoryHttpClient.java`

- public class InventoryHttpClient @Component
  - public InventoryHttpClient(RestTemplate rest)

### `src/main/java/dev/agentcontext/sample/order/client/PaymentClient.java`

- public interface PaymentClient @url})

### `src/main/java/dev/agentcontext/sample/order/client/TaxQuoteClient.java`

- public class TaxQuoteClient @Component
  - public TaxQuoteClient(WebClient web)

### `src/main/java/dev/agentcontext/sample/order/domain/CustomerSnapshot.java`

- public class CustomerSnapshotBuilder @Generated
  - public CustomerSnapshot build()
  - public CustomerSnapshotBuilder customerId(String customerId)
  - public CustomerSnapshotBuilder email(String email)
  - public CustomerSnapshotBuilder homeRegion(String homeRegion)
- public class CustomerSnapshot @Builder @Getter @Setter
  - public static CustomerSnapshotBuilder builder()
  - public String getEmail()
  - public CustomerTier getTier()
  - public boolean isTaxExempt()
  - public String getHomeRegion()

### `src/main/java/dev/agentcontext/sample/order/domain/CustomerTier.java`

- public enum CustomerTier
  - public int discountBasisPoints()

### `src/main/java/dev/agentcontext/sample/order/domain/LineItem.java`

- public record LineItem
  - public String sku()
  - public int quantity()

### `src/main/java/dev/agentcontext/sample/order/domain/Money.java`

- public record Money
  - public String currency()
  - public long cents()
  - public Money(long cents, String currency)
  - public static Money zero(String currency)
  - public static Money of(long cents, String currency)
  - public Money plus(Money other)
  - public Money timesBasisPoints(long basisPoints)
  - public boolean isZero()

### `src/main/java/dev/agentcontext/sample/order/domain/Order.java`

- public final class Order
  - public String id()
  - public String idempotencyKey()
  - public CustomerSnapshot customer()
  - public List lines()
  - public Money total()
  - public OrderStatus status()
  - public String paymentReference()
  - public void markCancelled()
  - private void requireStatus(OrderStatus expected)

### `src/main/java/dev/agentcontext/sample/order/domain/OrderException.java`

- public class OrderException
  - public OrderException(String code, String message)
  - public String code()

### `src/main/java/dev/agentcontext/sample/order/domain/OrderLine.java`

- public record OrderLine

### `src/main/java/dev/agentcontext/sample/order/domain/OrderReceipt.java`

- public record OrderReceipt

### `src/main/java/dev/agentcontext/sample/order/domain/OrderStatus.java`

- public enum OrderStatus

### `src/main/java/dev/agentcontext/sample/order/domain/PaymentRequest.java`

- public record PaymentRequest
  - public String idempotencyKey()

### `src/main/java/dev/agentcontext/sample/order/domain/PaymentResult.java`

- public record PaymentResult
  - public PaymentResult(PaymentStatus status, String reference, String reason)
  - public String reference()

### `src/main/java/dev/agentcontext/sample/order/domain/PaymentStatus.java`

- public enum PaymentStatus

### `src/main/java/dev/agentcontext/sample/order/domain/PlaceOrderCommand.java`

- public record PlaceOrderCommand
  - public String idempotencyKey()

### `src/main/java/dev/agentcontext/sample/order/domain/PriceQuote.java`

- public record PriceQuote

### `src/main/java/dev/agentcontext/sample/order/domain/Reservation.java`

- public record Reservation
  - public List lines()
  - public Reservation(String idempotencyKey, List lines, boolean backordered)
  - public String idempotencyKey()

### `src/main/java/dev/agentcontext/sample/order/messaging/OrderCommandListener.java`

- public class OrderCommandListener @failed) @Component

### `src/main/java/dev/agentcontext/sample/order/messaging/OrderEvents.java`

- public class OrderEvents @Service
  - public OrderEvents(KafkaTemplate kafka)

### `src/main/java/dev/agentcontext/sample/order/persistence/OrderEntity.java`

- public class OrderEntity @Entity @Table(name=orders)

### `src/main/java/dev/agentcontext/sample/order/persistence/OrderJpaRepository.java`

- public interface OrderJpaRepository

### `src/main/java/dev/agentcontext/sample/order/repo/InMemoryInventoryRepository.java`

- public final class InMemoryInventoryRepository
  - public InMemoryInventoryRepository()
  - public void put(String sku, int quantity)
  - private void seed()

### `src/main/java/dev/agentcontext/sample/order/repo/InMemoryOrderRepository.java`

- public final class InMemoryOrderRepository
  - public InMemoryOrderRepository()
  - public Optional findById(String id)

### `src/main/java/dev/agentcontext/sample/order/repo/InventoryRepository.java`

- public interface InventoryRepository
  - public abstract OptionalInt available(String sku)
  - public abstract void put(String sku, int onHand)
  - public abstract boolean tryDecrement(String sku, int quantity)
  - public abstract void increment(String sku, int quantity)

### `src/main/java/dev/agentcontext/sample/order/repo/OrderRepository.java`

- public interface OrderRepository
  - public abstract void save(Order order)
  - public abstract Optional findById(String id)
  - public abstract Optional findByIdempotencyKey(String idempotencyKey)

### `src/main/java/dev/agentcontext/sample/order/service/DiscountService.java`

- public interface DiscountService
  - public abstract Money discount(CustomerSnapshot customer, List items, Money subtotal)

### `src/main/java/dev/agentcontext/sample/order/service/DiscountServiceImpl.java`

- public class DiscountServiceImpl @Service
  - public DiscountServiceImpl()

### `src/main/java/dev/agentcontext/sample/order/service/InventoryService.java`

- public interface InventoryService
  - public abstract Reservation reserve(String idempotencyKey, List items)
  - public abstract void release(Reservation reservation)

### `src/main/java/dev/agentcontext/sample/order/service/InventoryServiceImpl.java`

- public class InventoryServiceImpl @Service
  - public InventoryServiceImpl(InventoryRepository inventory)

### `src/main/java/dev/agentcontext/sample/order/service/OrderService.java`

- public interface OrderService
  - public abstract OrderReceipt place(PlaceOrderCommand command)
  - public abstract Order get(String orderId)
  - public abstract Order cancel(String orderId)

### `src/main/java/dev/agentcontext/sample/order/service/OrderServiceImpl.java`

- public class OrderServiceImpl @Service
  - public OrderServiceImpl(OrderRepository orders, PricingService pricing, InventoryService inventory, PaymentService payments, OrderEvents events)
  - public Order get(String orderId)

### `src/main/java/dev/agentcontext/sample/order/service/PaymentService.java`

- public interface PaymentService
  - public abstract PaymentResult authorize(PaymentRequest request)

### `src/main/java/dev/agentcontext/sample/order/service/PaymentServiceImpl.java`

- public class PaymentServiceImpl @Service
  - public PaymentServiceImpl()

### `src/main/java/dev/agentcontext/sample/order/service/PricingService.java`

- public interface PricingService
  - public abstract PriceQuote price(CustomerSnapshot customer, List items, String shipToRegion)

### `src/main/java/dev/agentcontext/sample/order/service/PricingServiceImpl.java`

- public class PricingServiceImpl @Service
  - public PricingServiceImpl(PriceBook priceBook, DiscountService discounts, TaxService taxes, ShippingService shipping)

### `src/main/java/dev/agentcontext/sample/order/service/ShippingService.java`

- public interface ShippingService
  - public abstract Money quote(String shipToRegion, List items, List definitions)

### `src/main/java/dev/agentcontext/sample/order/service/ShippingServiceImpl.java`

- public class ShippingServiceImpl @Service
  - public ShippingServiceImpl()

### `src/main/java/dev/agentcontext/sample/order/service/TaxService.java`

- public interface TaxService
  - public abstract Money tax(CustomerSnapshot customer, String shipToRegion, Money taxable)

### `src/main/java/dev/agentcontext/sample/order/service/TaxServiceImpl.java`

- public class TaxServiceImpl @Service
  - public TaxServiceImpl()

