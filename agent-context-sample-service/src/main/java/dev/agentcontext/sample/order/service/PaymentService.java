package dev.agentcontext.sample.order.service;

import dev.agentcontext.sample.order.domain.PaymentRequest;
import dev.agentcontext.sample.order.domain.PaymentResult;

public interface PaymentService {
    PaymentResult authorize(PaymentRequest request);
}
