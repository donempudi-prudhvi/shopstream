package com.dprudhvi.shopstream.inventory.exception;

public class StockNotFoundException extends RuntimeException {
    public StockNotFoundException(Long productId){
        super("Product not found with id : "+ productId);
    }
}
