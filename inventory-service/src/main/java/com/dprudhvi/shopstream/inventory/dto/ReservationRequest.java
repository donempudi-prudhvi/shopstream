package com.dprudhvi.shopstream.inventory.dto;

public record ReservationRequest(Long orderId, Long productId, int quantity) {
}