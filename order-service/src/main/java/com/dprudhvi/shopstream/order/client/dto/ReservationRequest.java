package com.dprudhvi.shopstream.order.client.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record ReservationRequest(@NotNull Long orderId, @NotNull Long productId, @NotNull @Positive Integer quantity) {
}