package com.dprudhvi.shopstream.order.exception;

public class StockUnavailableException extends  RuntimeException{
    public StockUnavailableException(Long productId){
        super("Stock is unavailable for the product : "+ productId);
    }
    
}
