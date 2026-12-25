package com.dprudhvi.shopstream.order.client.dto;

import java.math.BigDecimal;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record PaymentRequest(@NotNull Long orderId, @NotNull @Positive @Digits(integer = 8, fraction = 2) BigDecimal amount) {
    
}
