Feature: Order placement, replay, rejection, and cancellation

  Scenario: A standard order is priced, reserved, and paid
    Given customer "cust-100" with email "ada@example.com" shipping to "CA"
    When the customer places order "key-1" for 1 x "CAB-USB-C"
    Then the operation succeeds
    And the receipt is not a replay
    And the order status is "PAID"
    And the order subtotal is 1299 cents
    And the order discount is 0 cents
    And the order tax is 94 cents
    And the order shipping is 599 cents
    And the order total is 1992 cents

  Scenario: Retrying the same idempotency key returns the original order
    Given customer "cust-100" with email "ada@example.com" shipping to "CA"
    When the customer places order "key-2" for 1 x "CAB-USB-C"
    And the customer places order "key-2" for 1 x "CAB-USB-C"
    Then the second receipt is a replay
    And both receipts reference the same order

  Scenario Outline: Invalid placement is rejected
    Given customer "<customer>" with email "<email>" shipping to "<region>"
    When the customer places order "key-invalid" for 1 x "CAB-USB-C"
    Then the operation fails with code "invalid" and message "<message>"

    Examples:
      | customer | email           | region | message                    |
      |          | ada@example.com | CA     | customer id is required    |
      | cust-1   | ada.example.com | CA     | a real email is required   |
      | cust-1   | ada@example.com |        | ship-to region is required |

  Scenario: An unknown SKU is rejected
    Given customer "cust-100" with email "ada@example.com" shipping to "CA"
    When the customer places order "key-sku" for 1 x "NOPE-1"
    Then the operation fails with code "unknown-sku" and message "no price for NOPE-1"

  Scenario: Payment is declined when the total exceeds the tier limit
    Given customer "cust-200" with email "bo@example.com" shipping to "CA"
    When the customer places order "key-limit" for 2 x "MON-27"
    Then the operation fails with code "payment-declined" and message "over-limit"

  Scenario: Payment is declined for a blocked region
    Given customer "cust-300" with email "cy@example.com" shipping to "XX"
    When the customer places order "key-blocked" for 1 x "CAB-USB-C"
    Then the operation fails with code "payment-declined" and message "region-blocked"

  Scenario: A paid order cannot be cancelled and remains retrievable
    Given customer "cust-400" with email "di@example.com" shipping to "CA"
    When the customer places order "key-cancel" for 1 x "CAB-USB-C"
    And the customer cancels the order
    Then the operation fails with code "already-paid" and message "paid orders are cancelled through a refund, not here"
    When the customer fetches the order
    Then the fetched order status is "PAID"

  Scenario: Fetching an unknown order fails
    Given customer "cust-500" with email "ed@example.com" shipping to "CA"
    When the customer fetches order "ord_missing"
    Then the operation fails with code "not-found" and message "order ord_missing was not found"
