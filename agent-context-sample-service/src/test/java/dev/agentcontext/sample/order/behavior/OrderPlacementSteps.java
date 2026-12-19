package dev.agentcontext.sample.order.behavior;

import dev.agentcontext.sample.order.OrderConfiguration;
import dev.agentcontext.sample.order.domain.CustomerSnapshot;
import dev.agentcontext.sample.order.domain.CustomerTier;
import dev.agentcontext.sample.order.domain.LineItem;
import dev.agentcontext.sample.order.domain.Money;
import dev.agentcontext.sample.order.domain.Order;
import dev.agentcontext.sample.order.domain.OrderException;
import dev.agentcontext.sample.order.domain.OrderReceipt;
import dev.agentcontext.sample.order.domain.PlaceOrderCommand;
import dev.agentcontext.sample.order.service.OrderService;
import io.cucumber.java.After;
import io.cucumber.java.Before;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Each scenario gets a fresh Spring context so inventory, idempotency, and
 * payment replay state never leak between scenarios.
 */
public class OrderPlacementSteps {
    private AnnotationConfigApplicationContext context;
    private OrderService orders;

    private String customerId;
    private String email;
    private String shipToRegion;

    private final List<OrderReceipt> receipts = new ArrayList<>();
    private OrderException failure;
    private Order fetched;

    @Before
    public void startOrderService() {
        context = new AnnotationConfigApplicationContext(OrderConfiguration.class);
        orders = context.getBean(OrderService.class);
    }

    @After
    public void stopOrderService() {
        context.close();
    }

    @Given("customer {string} with email {string} shipping to {string}")
    public void customerWithEmailShippingTo(String customerId, String email, String shipToRegion) {
        this.customerId = customerId;
        this.email = email;
        this.shipToRegion = shipToRegion;
    }

    @When("the customer places order {string} for {int} x {string}")
    public void theCustomerPlacesOrder(String idempotencyKey, int quantity, String sku) {
        failure = null;
        CustomerSnapshot customer = CustomerSnapshot.builder()
                .customerId(customerId)
                .email(email)
                .tier(CustomerTier.STANDARD)
                .taxExempt(false)
                .build();
        try {
            receipts.add(orders.place(new PlaceOrderCommand(
                    idempotencyKey,
                    customer,
                    List.of(new LineItem(sku, quantity)),
                    shipToRegion
            )));
        } catch (OrderException exception) {
            failure = exception;
        }
    }

    @When("the customer cancels the order")
    public void theCustomerCancelsTheOrder() {
        failure = null;
        try {
            orders.cancel(lastReceipt().orderId());
        } catch (OrderException exception) {
            failure = exception;
        }
    }

    @When("the customer fetches the order")
    public void theCustomerFetchesTheOrder() {
        fetchOrder(lastReceipt().orderId());
    }

    @When("the customer fetches order {string}")
    public void theCustomerFetchesOrder(String orderId) {
        fetchOrder(orderId);
    }

    @Then("the operation succeeds")
    public void theOperationSucceeds() {
        assertEquals(null, failure, "unexpected failure");
    }

    @Then("the receipt is not a replay")
    public void theReceiptIsNotAReplay() {
        assertFalse(lastReceipt().replayed());
    }

    @Then("the second receipt is a replay")
    public void theSecondReceiptIsAReplay() {
        assertTrue(receipts.get(1).replayed());
    }

    @Then("both receipts reference the same order")
    public void bothReceiptsReferenceTheSameOrder() {
        assertEquals(receipts.get(0).orderId(), receipts.get(1).orderId());
    }

    @Then("the order status is {string}")
    public void theOrderStatusIs(String expected) {
        assertEquals(expected, lastReceipt().status().name());
    }

    @Then("the order subtotal is {long} cents")
    public void theOrderSubtotalIs(long expectedCents) {
        assertAmount(lastReceipt().order().subtotal(), expectedCents, "subtotal");
    }

    @Then("the order discount is {long} cents")
    public void theOrderDiscountIs(long expectedCents) {
        assertAmount(lastReceipt().order().discount(), expectedCents, "discount");
    }

    @Then("the order tax is {long} cents")
    public void theOrderTaxIs(long expectedCents) {
        assertAmount(lastReceipt().order().tax(), expectedCents, "tax");
    }

    @Then("the order shipping is {long} cents")
    public void theOrderShippingIs(long expectedCents) {
        assertAmount(lastReceipt().order().shipping(), expectedCents, "shipping");
    }

    @Then("the order total is {long} cents")
    public void theOrderTotalIs(long expectedCents) {
        assertAmount(lastReceipt().order().total(), expectedCents, "total");
    }

    @Then("the fetched order status is {string}")
    public void theFetchedOrderStatusIs(String expected) {
        assertNotNull(fetched, "expected the order to be fetched");
        assertEquals(expected, fetched.status().name());
    }

    @Then("the operation fails with code {string} and message {string}")
    public void theOperationFails(String code, String message) {
        assertNotNull(failure, "expected the operation to fail");
        assertEquals(code, failure.code());
        assertEquals(message, failure.getMessage());
    }

    private void fetchOrder(String orderId) {
        failure = null;
        fetched = null;
        try {
            fetched = orders.get(orderId);
        } catch (OrderException exception) {
            failure = exception;
        }
    }

    private OrderReceipt lastReceipt() {
        assertFalse(receipts.isEmpty(), "no order has been placed");
        return receipts.get(receipts.size() - 1);
    }

    private static void assertAmount(Money actual, long expectedCents, String component) {
        assertEquals(expectedCents, actual.cents(), component);
    }
}
