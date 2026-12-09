package com.dprudhvi.shopstream.user.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.dprudhvi.shopstream.user.dto.RegisterRequest;
import com.dprudhvi.shopstream.user.dto.UserResponse;
import com.dprudhvi.shopstream.user.entity.User;
import com.dprudhvi.shopstream.user.exception.EmailAlreadyExistsException;
import com.dprudhvi.shopstream.user.repository.UserRepository;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {

    @Mock
    private UserRepository repository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @InjectMocks
    private UserService service;

    @Test
    void register_savesHashedPasswordAndRole_andReturnsResponse() {
        when(repository.existsByEmail("useremail@gmail.com")).thenReturn(false);
        when(passwordEncoder.encode("password12")).thenReturn("hashed-value");
        when(repository.saveAndFlush(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            u.setId(1L);
            return u;
        });

        UserResponse response = service.register(new RegisterRequest("useremail@gmail.com", "password12"));

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(repository).saveAndFlush(captor.capture());
        User saved = captor.getValue();
        assertEquals("hashed-value", saved.getPasswordHash());
        assertNotEquals("password12", saved.getPasswordHash());
        assertEquals("ROLE_USER", saved.getRole());

        assertEquals(1L, response.id());
        assertEquals("useremail@gmail.com", response.email());
        assertEquals("ROLE_USER", response.role());
    }

    @Test
    void register_storesEmailTrimmedAndLowerCased() {
        when(repository.existsByEmail("useremail@gmail.com")).thenReturn(false);
        when(passwordEncoder.encode("password12")).thenReturn("hashed-value");
        when(repository.saveAndFlush(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        service.register(new RegisterRequest("  UserEmail@Gmail.com ", "password12"));

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(repository).saveAndFlush(captor.capture());
        assertEquals("useremail@gmail.com", captor.getValue().getEmail());
    }

    @Test
    void register_throwsConflict_andNeverSaves_whenEmailExists() {
        when(repository.existsByEmail("useremail@gmail.com")).thenReturn(true);

        assertThrows(EmailAlreadyExistsException.class,
                () -> service.register(new RegisterRequest("useremail@gmail.com", "password12")));

        verify(repository, never()).saveAndFlush(any(User.class));
    }
}