package com.dprudhvi.shopstream.order.client.dto;

import java.time.Instant;

import com.dprudhvi.shopstream.order.client.entity.ReservationStatus;

public record ReservationResponse(Long  id, Long orderId, Long productId, Integer quantity, ReservationStatus status, Instant createdAt) {
    
}
