package com.dprudhvi.shopstream.user.exception;

public class EmailAlreadyExistsException extends  RuntimeException{
    
    public EmailAlreadyExistsException(String email){
        super("Email Already Exists");
    }
}
