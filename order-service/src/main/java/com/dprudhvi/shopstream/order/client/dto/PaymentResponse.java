package com.dprudhvi.shopstream.order.client.dto;

import java.math.BigDecimal;
import java.time.Instant;

import com.dprudhvi.shopstream.order.client.entity.PaymentStatus;


public record PaymentResponse(Long id, Long orderId, BigDecimal amount, PaymentStatus status, Instant createdAt ) {
    
}
