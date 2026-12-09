package com.dprudhvi.shopstream.user.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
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
import com.dprudhvi.shopstream.user.exception.InvalidCredentialsException;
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
    @Test
    void login_normalizesEmail_beforeLookup() {
        User user = user("useremail@gmail.com", "stored-hash");
        when(userRepository.findByEmail("useremail@gmail.com")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("password12", "stored-hash")).thenReturn(true);
        when(tokenService.generateToken(user)).thenReturn("jwt-token");
        when(tokenService.expirySeconds()).thenReturn(3600L);

        authService.login(new LoginRequest("  UserEmail@Gmail.com ", "password12"));

        verify(userRepository).findByEmail("useremail@gmail.com");
    }

     @Test
    void login_throwsInvalidCredentials_whenPasswordWrong() {
        User user = user("useremail@gmail.com", "stored-hash");
        when(userRepository.findByEmail("useremail@gmail.com")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("wrong-pass", "stored-hash")).thenReturn(false);

        assertThrows(InvalidCredentialsException.class,
                () -> authService.login(new LoginRequest("useremail@gmail.com", "wrong-pass")));

        verify(tokenService, never()).generateToken(any());
    }
    @Test
    void login_throwsInvalidCredentials_whenEmailUnknown() {
        when(userRepository.findByEmail("nobody@gmail.com")).thenReturn(Optional.empty());

        assertThrows(InvalidCredentialsException.class,
                () -> authService.login(new LoginRequest("nobody@gmail.com", "password12")));

        verify(tokenService, never()).generateToken(any());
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
