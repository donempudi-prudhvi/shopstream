package com.dprudhvi.shopstream.payment.exception;

public class PaymentNotRefundableException extends RuntimeException{
    public PaymentNotRefundableException(Long orderId){
        super("Payment not refundable for the order : " + orderId);
    }
}
