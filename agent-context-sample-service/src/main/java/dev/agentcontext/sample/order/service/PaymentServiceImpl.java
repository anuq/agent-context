package dev.agentcontext.sample.order.service;

import dev.agentcontext.sample.order.domain.CustomerTier;
import dev.agentcontext.sample.order.domain.PaymentRequest;
import dev.agentcontext.sample.order.domain.PaymentResult;
import dev.agentcontext.sample.order.domain.PaymentStatus;
import org.springframework.stereotype.Service;

import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

@Service
public class PaymentServiceImpl implements PaymentService {
    private static final Set<String> BLOCKED_REGIONS = Set.of("XX", "ZZ");
    private final ConcurrentMap<String, PaymentResult> byKey = new ConcurrentHashMap<>();

    @Override
    public PaymentResult authorize(PaymentRequest request) {
        PaymentResult existing = byKey.get(request.idempotencyKey());
        if (existing != null) {
            return new PaymentResult(PaymentStatus.DUPLICATE, existing.reference(), "replay");
        }
        String decline = declineReason(request);
        PaymentResult result;
        if (decline != null) {
            result = new PaymentResult(PaymentStatus.DECLINED, null, decline);
        } else {
            String reference = "pay_" + request.idempotencyKey().toLowerCase(Locale.ROOT);
            result = new PaymentResult(PaymentStatus.AUTHORIZED, reference, "approved");
        }
        PaymentResult winner = byKey.putIfAbsent(request.idempotencyKey(), result);
        return winner == null ? result : new PaymentResult(PaymentStatus.DUPLICATE, winner.reference(), "replay");
    }

    private static String declineReason(PaymentRequest request) {
        if (request.amount().cents() <= 0) {
            return "zero-amount";
        }
        CustomerTier tier = request.tier() == null ? CustomerTier.STANDARD : request.tier();
        if (request.amount().cents() > tier.paymentLimitCents()) {
            return "over-limit";
        }
        String region = request.shipToRegion() == null ? "" : request.shipToRegion().trim().toUpperCase(Locale.ROOT);
        if (BLOCKED_REGIONS.contains(region)) {
            return "region-blocked";
        }
        if (request.customerId() == null || request.customerId().isBlank()) {
            return "missing-customer";
        }
        return null;
    }
}
