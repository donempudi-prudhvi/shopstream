package com.dprudhvi.shopstream.inventory.dto;

import java.time.Instant;

import com.dprudhvi.shopstream.inventory.entity.ReservationStatus;

public record ReservationResponse(Long  id, Long orderId, Long productId, Integer quantity, ReservationStatus status, Instant createdAt) {
    
}
