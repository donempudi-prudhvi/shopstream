package com.dprudhvi.shopstream.user.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.dprudhvi.shopstream.user.dto.LoginRequest;
import com.dprudhvi.shopstream.user.dto.TokenResponse;
import com.dprudhvi.shopstream.user.entity.User;
import com.dprudhvi.shopstream.user.repository.UserRepository;
import com.dprudhvi.shopstream.user.service.AuthService;
import com.dprudhvi.shopstream.user.service.TokenService;

@ExtendWith(MockitoExtension.class) 
public class AuthServiceTest {
    
    @Mock 
    private TokenService tokenService;
    
    @Mock 
    private UserRepository userRepository;

     @Mock 
    private PasswordEncoder passwordEncoder;
    
    @InjectMocks 
    private  AuthService authService;

    @Test 
    public void return_200_whenCredentialsMatch(){
        User user = user("useremail@gmail.com","stored-hash");

        when(userRepository.findByEmail("useremail@gmail.com")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("password12", "stored-hash")).thenReturn(true);
        when(tokenService.generateToken(user)).thenReturn("jwt-token");
        when(tokenService.expirySeconds()).thenReturn(3600L);

        TokenResponse response = authService.login(new LoginRequest("useremail@gmail.com", "password12"));

        assertEquals("jwt-token", response.accessToken());
        assertEquals("Bearer", response.tokenType());
        assertEquals(3600L, response.expiresInSeconds());
    }

    private User user(String email, String hash){
        User u = new User();
        u.setEmail(email);
        u.setId(1L);
        u.setRole("ROLE_USER");
        u.setPasswordHash(hash);
        return u;
    }
   
}
