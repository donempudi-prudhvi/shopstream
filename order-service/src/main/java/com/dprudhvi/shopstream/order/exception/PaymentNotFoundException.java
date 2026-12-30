package com.dprudhvi.shopstream.order.exception;

public class PaymentNotFoundException  extends  RuntimeException{
    public PaymentNotFoundException(Long orderId){
        super("Payment not found for the order : "+orderId );
    }
}
