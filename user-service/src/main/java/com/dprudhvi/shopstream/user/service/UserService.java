package com.dprudhvi.shopstream.user.service;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.dprudhvi.shopstream.user.dto.RegisterRequest;
import com.dprudhvi.shopstream.user.dto.UserResponse;
import com.dprudhvi.shopstream.user.entity.User;
import com.dprudhvi.shopstream.user.exception.EmailAlreadyExistsException;
import com.dprudhvi.shopstream.user.exception.GlobalExceptionHandler;
import com.dprudhvi.shopstream.user.repository.UserRepository;

@Service 
public class UserService {
    
    private final PasswordEncoder passwordEncoder;
    public  final UserRepository userRepository;
    
    public UserService(UserRepository userRepository, PasswordEncoder passwordEncoder){
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional
    public UserResponse register(RegisterRequest request){
        String email = request.email().toLowerCase().trim();
     
        if(this.userRepository.existsByEmail(email)){
            throw new EmailAlreadyExistsException(email);
        }
        User u = new User();
        apply(request, u);
        return toResponse(this.userRepository.saveAndFlush(u));
        
    } 
    private UserResponse toResponse(User user){
       return new UserResponse(user.getId(), user.getEmail(), user.getRole(), user.getCreatedAt());
    }
    private void apply(RegisterRequest registerRequest, User u){
        u.setEmail(registerRequest.email());
        u.setPasswordHash(passwordEncoder.encode(registerRequest.password()));
        u.setRole("ROLE_USER");
    }
}
