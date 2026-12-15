package com.dprudhvi.shopstream.inventory.dto;

public record ReservationResponse(long id, Long orderId, Long productId, int quantity) {
    
}
