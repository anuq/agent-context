# agent-context-sample-service

Order microservice used as the benchmark fixture. `OrderGraphEndToEndTest` builds the graph in-process after `target/classes` exists and checks bytecode origin, `IMPLEMENTS` links, framework edges, cache hits, and deterministic output.

Runtime wiring is in `OrderConfiguration`. Place, get, and cancel go through `OrderController` and `OrderServiceImpl`. Persistence on that path is `InMemoryOrderRepository`. `OrderJpaRepository` and `OrderEntity` are present so the graph can record JPA `TABLE` / `PERSISTS` edges. `PaymentClient`, `InventoryHttpClient`, and `TaxQuoteClient` declare the Feign, `RestTemplate`, and `WebClient` call sites the linker indexes. The place-order path itself calls `PaymentServiceImpl`, `InventoryServiceImpl`, and `TaxServiceImpl`.

## Request, event, and persistence flow

```mermaid
flowchart TD
  caller["HTTP caller"]
  controller["OrderController"]
  snapshot["CustomerSnapshot<br/>Lombok builder and accessors"]
  orders["OrderServiceImpl"]
  pricing["PricingServiceImpl"]
  discount["DiscountServiceImpl"]
  tax["TaxServiceImpl"]
  shipping["ShippingServiceImpl"]
  priceBook["PriceBook"]
  inventory["InventoryServiceImpl"]
  stock["InMemoryInventoryRepository"]
  payment["PaymentServiceImpl"]
  repo["InMemoryOrderRepository"]
  events["OrderEvents"]
  paid["Kafka orders.paid"]
  listener["OrderCommandListener"]
  commands["Kafka orders.commands"]
  failed["Kafka orders.failed"]
  config["OrderConfiguration"]
  feign["PaymentClient<br/>FeignClient payment"]
  rest["InventoryHttpClient<br/>RestTemplate"]
  web["TaxQuoteClient<br/>WebClient"]
  jpa["OrderJpaRepository"]
  entity["OrderEntity<br/>table orders"]
  bytecode["BytecodeParser<br/>CustomerSnapshot.getEmail"]

  caller --> controller
  controller --> snapshot
  controller --> orders
  orders --> pricing
  pricing --> discount
  pricing --> tax
  pricing --> shipping
  pricing --> priceBook
  orders --> inventory
  inventory --> stock
  orders --> payment
  orders --> repo
  orders --> events
  events --> paid
  paid --> events
  commands --> listener
  failed --> listener
  config --> orders
  config --> rest
  config --> web
  config --> events
  snapshot --> bytecode
  jpa --> entity
  payment -.->|"indexed Feign client"| feign
  inventory -.->|"indexed RestTemplate client"| rest
  tax -.->|"indexed WebClient client"| web
  repo -.->|"indexed JPA types"| jpa
```

Place-order steps inside `OrderServiceImpl.placeNew`:

1. `PricingServiceImpl.price` looks up each SKU in `PriceBook`, then applies discount, tax, and shipping.
2. `InventoryServiceImpl.reserve` decrements `InMemoryInventoryRepository`.
3. `PaymentServiceImpl.authorize` accepts or declines in process.
4. On success the order is saved and `OrderEvents.publishPaid` sends `orders.paid` when a `KafkaTemplate` is present. `OrderConfiguration` currently constructs `OrderEvents` with a null template, so the publish is a no-op at runtime. The source call site is still indexed.
5. On payment decline or later failure the reservation is released and the order is marked failed.

`OrderController` builds `CustomerSnapshot` with the Lombok builder and reads `getEmail` and the other accessors. Those methods are absent from handwritten source. After compile, `BytecodeParser` records them with origin `BYTECODE`.

## Indexed framework surface

| Kind | Sample types |
| --- | --- |
| Endpoints | `OrderController`: `POST /orders`, `GET /orders/{orderId}`, `POST /orders/{orderId}/cancel` |
| Feign | `PaymentClient`: `POST /payments/authorizations`, url `${payment.url}` |
| HTTP clients | `InventoryHttpClient.stock` (`RestTemplate` `GET http://inventory/stock/{sku}`), `TaxQuoteClient.rate` (`WebClient` `GET http://tax/rates/{region}`) |
| Kafka | `OrderEvents` produces and consumes `orders.paid`. `OrderCommandListener` consumes `orders.commands` and `orders.failed`. |
| JPA | `OrderEntity` maps table `orders`. `OrderJpaRepository` extends `JpaRepository<OrderEntity, String>`. |

## Class roles

### Application

| Class | Role |
| --- | --- |
| `OrderApplication` | Starts an `AnnotationConfigApplicationContext` on `OrderConfiguration` and resolves `OrderService`. |
| `OrderConfiguration` | `@Bean` wiring for repositories, services, `RestTemplate`, `WebClient`, HTTP clients, and `OrderEvents`. |

### API

| Class | Role |
| --- | --- |
| `OrderController` | `@RestController` at `/orders`. Place builds a `CustomerSnapshot` and calls `OrderService.place`. |
| `PlaceOrderRequest` | Incoming place-order body. |
| `OrderResponse` | API view of an `Order`. |

### Services

| Class | Role |
| --- | --- |
| `OrderService` / `OrderServiceImpl` | Place, get, and cancel. Place is idempotent on the command key. |
| `PricingService` / `PricingServiceImpl` | Line prices from `PriceBook`, then discount, tax, and shipping. |
| `DiscountService` / `DiscountServiceImpl` | Tier, quantity, and home-region discount. |
| `TaxService` / `TaxServiceImpl` | Region basis points, with a tax-exempt short circuit. |
| `ShippingService` / `ShippingServiceImpl` | Zone freight from weight and hazardous flags. |
| `InventoryService` / `InventoryServiceImpl` | Reserve and release stock by idempotency key. |
| `PaymentService` / `PaymentServiceImpl` | In-process authorize, including replay of the same idempotency key. |

### Clients and messaging

| Class | Role |
| --- | --- |
| `PaymentClient` | `@FeignClient(name = "payment", url = "${payment.url}", path = "/payments")`. |
| `InventoryHttpClient` | `RestTemplate` stock lookup. |
| `TaxQuoteClient` | `WebClient` tax-rate lookup. |
| `OrderEvents` | Publishes `orders.paid` and listens on the same topic. |
| `OrderCommandListener` | `@KafkaListener` on `orders.commands` and `orders.failed`. |

### Persistence and catalog

| Class | Role |
| --- | --- |
| `OrderRepository` / `InMemoryOrderRepository` | Runtime order store used by `OrderServiceImpl`. |
| `InventoryRepository` / `InMemoryInventoryRepository` | Runtime stock store used by `InventoryServiceImpl`. |
| `OrderEntity` | JPA entity for table `orders`. |
| `OrderJpaRepository` | Spring Data repository for `OrderEntity`. |
| `PriceBook` / `SkuDefinition` | In-memory catalog of unit price, weight, and hazardous flag. |

### Domain

| Class | Role |
| --- | --- |
| `CustomerSnapshot` | Lombok `@Getter` `@Setter` `@Builder` customer facts. Accessors exist only in bytecode. |
| `CustomerTier` | Discount basis points and payment limit. |
| `PlaceOrderCommand` | Validated place input, including the customer snapshot. |
| `Order` / `OrderLine` / `LineItem` / `OrderReceipt` | Order aggregate, priced lines, request lines, and place result. |
| `PriceQuote` / `Money` | Pricing result and cent amounts. |
| `Reservation` | Held inventory for one idempotency key. |
| `PaymentRequest` / `PaymentResult` / `PaymentStatus` | Authorize input and outcome. |
| `OrderStatus` | `DRAFT`, `PRICED`, `RESERVED`, `AUTHORIZED`, `PAID`, `CANCELLED`, `FAILED`. |
| `OrderException` | Domain failure with a stable code. |
