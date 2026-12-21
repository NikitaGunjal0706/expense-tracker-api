package com.nikita.expense_tracker.service;

import com.nikita.expense_tracker.dto.AuthResponse;
import com.nikita.expense_tracker.dto.LoginRequest;
import com.nikita.expense_tracker.dto.RegisterRequest;
import com.nikita.expense_tracker.exception.AuthenticationFailedException;
import com.nikita.expense_tracker.exception.ConflictException;
import com.nikita.expense_tracker.exception.TooManyRequestsException;
import com.nikita.expense_tracker.model.User;
import com.nikita.expense_tracker.repository.UserRepository;
import com.nikita.expense_tracker.support.MutableClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    private static final String PASSWORD = "correct-horse-1";

    @Mock
    private UserRepository users;

    @Mock
    private JwtService jwtService;

    // Real BCrypt (cheap strength 4) so the tests prove real hashing, not a mock's behaviour.
    private final PasswordEncoder encoder = new BCryptPasswordEncoder(4);

    private MutableClock clock;
    private AuthService service;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(Instant.parse("2026-12-21T10:00:00Z"));
        service = new AuthService(users, encoder, jwtService, new LoginAttemptLimiter(clock));
    }

    private User existingUser() {
        return new User("a@b.com", encoder.encode(PASSWORD));
    }

    @Test
    void register_storesABcryptHash_neverThePlainPassword_andLowercasesTheEmail() {
        when(users.existsByEmail("a@b.com")).thenReturn(false);
        when(users.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
        when(jwtService.issue(any(User.class))).thenReturn(new JwtService.IssuedToken("tok", 3600));

        AuthResponse response = service.register(new RegisterRequest("  A@B.com ", PASSWORD));

        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(users).save(saved.capture());
        assertThat(saved.getValue().getEmail()).isEqualTo("a@b.com");
        assertThat(saved.getValue().getPasswordHash()).isNotEqualTo(PASSWORD);
        assertThat(encoder.matches(PASSWORD, saved.getValue().getPasswordHash())).isTrue();
        assertThat(response.token()).isEqualTo("tok");
    }

    @Test
    void register_duplicateEmail_throwsConflictAndSavesNothing() {
        when(users.existsByEmail("a@b.com")).thenReturn(true);

        assertThatThrownBy(() -> service.register(new RegisterRequest("a@b.com", PASSWORD)))
                .isInstanceOf(ConflictException.class);
        verify(users, never()).save(any(User.class));
    }

    @Test
    void login_correctPassword_returnsToken() {
        when(users.findByEmail("a@b.com")).thenReturn(Optional.of(existingUser()));
        when(jwtService.issue(any(User.class))).thenReturn(new JwtService.IssuedToken("tok", 3600));

        AuthResponse response = service.login(new LoginRequest("A@B.com", PASSWORD));

        assertThat(response.token()).isEqualTo("tok");
        assertThat(response.tokenType()).isEqualTo("Bearer");
    }

    @Test
    void login_wrongPassword_andUnknownEmail_giveTheSameError() {
        when(users.findByEmail("a@b.com")).thenReturn(Optional.of(existingUser()));
        when(users.findByEmail("nobody@b.com")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.login(new LoginRequest("a@b.com", "wrong-password-1")))
                .isInstanceOf(AuthenticationFailedException.class)
                .hasMessage("Invalid email or password");
        assertThatThrownBy(() -> service.login(new LoginRequest("nobody@b.com", "wrong-password-1")))
                .isInstanceOf(AuthenticationFailedException.class)
                .hasMessage("Invalid email or password");
    }

    @Test
    void login_fiveFailures_lockOutEvenTheCorrectPassword_untilTheWindowPasses() {
        when(users.findByEmail("a@b.com")).thenReturn(Optional.of(existingUser()));
        when(jwtService.issue(any(User.class))).thenReturn(new JwtService.IssuedToken("tok", 3600));

        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> service.login(new LoginRequest("a@b.com", "wrong-password-1")))
                    .isInstanceOf(AuthenticationFailedException.class);
        }

        assertThatThrownBy(() -> service.login(new LoginRequest("a@b.com", PASSWORD)))
                .isInstanceOf(TooManyRequestsException.class);

        clock.advance(Duration.ofMinutes(16));

        assertThat(service.login(new LoginRequest("a@b.com", PASSWORD)).token()).isEqualTo("tok");
    }
}
