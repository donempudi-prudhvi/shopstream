package com.dprudhvi.shopstream.order.exception;

public class PaymentRejectedException extends RuntimeException{
    public PaymentRejectedException(Long orderId){
        super("Payment rejected for the order : "+ orderId);
    }
}
