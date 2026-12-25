package com.dprudhvi.shopstream.order.exception;

public class ProductNotFoundException extends  RuntimeException{
    public ProductNotFoundException(Long productId){
        super("Product not found with the id : "+ productId);
    }
}
