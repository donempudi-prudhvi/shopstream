package com.dprudhvi.shopstream.payment.exception;

public class PaymentNotFoundException extends RuntimeException{
    public PaymentNotFoundException(Long orderId){
        super("Payment not found");
    }
}
