package com.dprudhvi.shopstream.order.dto;

import java.math.BigDecimal;

import com.dprudhvi.shopstream.order.entity.OrderStatus;

public record OrderEvent(Long orderId, String customerEmail, OrderStatus status, BigDecimal amount) {
} 