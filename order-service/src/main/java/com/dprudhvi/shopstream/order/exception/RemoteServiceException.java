package com.dprudhvi.shopstream.order.exception;

public class RemoteServiceException extends  RuntimeException{
    public RemoteServiceException(String service, Throwable cause){
        super("Call to " + service + " failed", cause);
    }
}
