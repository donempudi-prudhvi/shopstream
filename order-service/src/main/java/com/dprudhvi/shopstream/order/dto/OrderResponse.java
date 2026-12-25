package com.dprudhvi.shopstream.order.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import com.dprudhvi.shopstream.order.entity.OrderStatus;

public record OrderResponse(Long id, OrderStatus status, BigDecimal amount, List<OrderItemResponse> items, Instant createdAt) {
    
}
