package com.dprudhvi.shopstream.payment.exception;

public class PaymentAmountMismatchException extends RuntimeException{
    public PaymentAmountMismatchException(Long orderId){
        super("Amount paid does not match with the order : " + orderId);
    }
}
