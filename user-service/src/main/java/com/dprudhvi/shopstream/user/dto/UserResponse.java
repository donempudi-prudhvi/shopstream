package com.dprudhvi.shopstream.user.dto;

import java.time.Instant;

public record UserResponse(Long id, String email, String role, Instant created_at){
    
}
