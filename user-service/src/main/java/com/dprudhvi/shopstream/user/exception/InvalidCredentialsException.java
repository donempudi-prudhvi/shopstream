package com.dprudhvi.shopstream.user.exception;

public class InvalidCredentialsException extends  RuntimeException{

    public InvalidCredentialsException() {
        super("Invalid email or password");
    }
   
}
