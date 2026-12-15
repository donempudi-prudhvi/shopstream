package com.dprudhvi.shopstream.inventory.exception;

public class InsufficientStockException extends RuntimeException{
    public InsufficientStockException(Long productId, int requested,int available){
        super("Requested stock with value : " + requested + " is not available for the product : " + productId + " Current stock :"+ available);
    }
}
