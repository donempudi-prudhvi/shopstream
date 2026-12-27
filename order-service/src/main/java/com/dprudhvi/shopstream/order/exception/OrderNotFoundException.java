package com.dprudhvi.shopstream.order.exception;

public class OrderNotFoundException extends RuntimeException{
    public OrderNotFoundException(Long orderId){
        super("Order not found with the id : "+ orderId);
    }
}
