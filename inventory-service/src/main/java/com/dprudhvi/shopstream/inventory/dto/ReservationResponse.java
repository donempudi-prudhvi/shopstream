package com.dprudhvi.shopstream.inventory.dto;

import java.time.Instant;

import com.dprudhvi.shopstream.inventory.entity.ReservationStatus;

public record ReservationResponse(long id, Long orderId, Long productId, int quantity, ReservationStatus status, Instant createdAt) {
    
}
