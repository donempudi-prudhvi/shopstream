package com.dprudhvi.shopstream.user.service;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.dprudhvi.shopstream.user.dto.LoginRequest;
import com.dprudhvi.shopstream.user.dto.TokenResponse;
import com.dprudhvi.shopstream.user.entity.User;
import com.dprudhvi.shopstream.user.exception.InvalidCredentialsException;
import com.dprudhvi.shopstream.user.repository.UserRepository;

@Service
public class AuthService {
    
    private final UserRepository userRepository;
    private final TokenService tokenService;
    private final PasswordEncoder passwordEncoder;
    private final String dummyHash;

    public AuthService(UserRepository userRepository, TokenService tokenService, PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.tokenService = tokenService;
        this.passwordEncoder = passwordEncoder;
        this.dummyHash = passwordEncoder.encode("dummy-password");
    }

    @Transactional(readOnly = true)
    public TokenResponse login(LoginRequest request) {
        String email = request.email().trim().toLowerCase();
        User user = userRepository.findByEmail(email).orElse(null);
        String hash = (user != null) ? user.getPasswordHash() : dummyHash;
        boolean ok = passwordEncoder.matches(request.password(), hash);
        if (user == null || !ok) {
            throw new InvalidCredentialsException();
        }
        return new TokenResponse(tokenService.generateToken(user), "Bearer", tokenService.expirySeconds());
    }
}
