package com.dprudhvi.shopstream.payment.dto;

import java.math.BigDecimal;
import java.time.Instant;

import com.dprudhvi.shopstream.payment.entity.PaymentStatus;

public record PaymentResponse(Long id, Long orderId, BigDecimal amount, PaymentStatus status, Instant createdAt ) {
    
}
