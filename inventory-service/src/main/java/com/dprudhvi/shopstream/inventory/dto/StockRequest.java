package com.dprudhvi.shopstream.inventory.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record StockRequest(@Positive @NotNull Integer quantity) {
    
}
