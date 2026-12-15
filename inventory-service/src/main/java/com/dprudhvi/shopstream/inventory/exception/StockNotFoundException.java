package com.dprudhvi.shopstream.inventory.exception;

public class StockNotFoundException extends RuntimeException {
    public StockNotFoundException(long productId){
        super("Product not found with id : "+ productId);
    }
}
