package com.dprudhvi.shopstream.inventory.exception;

public class ReservationNotFoundException extends  RuntimeException{
    public ReservationNotFoundException(int orderId, long productId){
        super(orderId + " Does not exists with the product "+productId);
    }
}
