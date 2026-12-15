package com.dprudhvi.shopstream.inventory.exception;

public class ReservationNotFoundException extends  RuntimeException{
    public ReservationNotFoundException(Long orderId, Long productId){
        super(orderId + " Does not exists with the product "+productId);
    }
}
