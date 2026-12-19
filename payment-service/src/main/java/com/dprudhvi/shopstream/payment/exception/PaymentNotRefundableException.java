package com.dprudhvi.shopstream.payment.exception;

public class PaymentNotRefundableException extends RuntimeException{
    public PaymentNotRefundableException(){
        super("Payment not refundable");
    }
}
