package com.dprudhvi.shopstream.user.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.dprudhvi.shopstream.user.dto.LoginRequest;
import com.dprudhvi.shopstream.user.dto.RegisterRequest;
import com.dprudhvi.shopstream.user.dto.TokenResponse;
import com.dprudhvi.shopstream.user.dto.UserResponse;
import com.dprudhvi.shopstream.user.service.AuthService;
import com.dprudhvi.shopstream.user.service.UserService;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;


@RestController 
@RequestMapping("/api/auth") 
public class AuthController {
    public final UserService userService;
    public final AuthService authService;
    public AuthController(UserService userService, AuthService authService){
        this.userService = userService;
        this.authService = authService;
    }
    
    @PostMapping("/register")
    public ResponseEntity<UserResponse> createUser(@Valid  @RequestBody RegisterRequest request){
        UserResponse createUserResponse = this.userService.register(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(createUserResponse);
    }

    @PostMapping("/login")
    public ResponseEntity<TokenResponse> login(@Valid  @RequestBody LoginRequest request){
        TokenResponse response =  this.authService.login(request);
        return ResponseEntity.status(HttpStatus.OK).body(response);
    } 
}
