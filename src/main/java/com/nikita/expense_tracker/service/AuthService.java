package com.nikita.expense_tracker.service;

import com.nikita.expense_tracker.dto.AuthResponse;
import com.nikita.expense_tracker.dto.LoginRequest;
import com.nikita.expense_tracker.dto.RegisterRequest;
import com.nikita.expense_tracker.exception.AuthenticationFailedException;
import com.nikita.expense_tracker.exception.ConflictException;
import com.nikita.expense_tracker.model.User;
import com.nikita.expense_tracker.repository.UserRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.Locale;

@Service
public class AuthService {

    static final String BAD_CREDENTIALS = "Invalid email or password";

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final LoginAttemptLimiter limiter;

    // Compared against when the email does not exist, so "unknown email" and "wrong password"
    // take about the same time and cannot be told apart by timing.
    private final String dummyHash;

    public AuthService(UserRepository userRepository, PasswordEncoder passwordEncoder,
                       JwtService jwtService, LoginAttemptLimiter limiter) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.limiter = limiter;
        this.dummyHash = passwordEncoder.encode("not-a-real-password");
    }

    public AuthResponse register(RegisterRequest request) {
        String email = normalize(request.email());
        if (userRepository.existsByEmail(email)) {
            throw new ConflictException("An account with this email already exists");
        }
        User saved;
        try {
            saved = userRepository.save(new User(email, passwordEncoder.encode(request.password())));
        } catch (DataIntegrityViolationException e) {
            // two people registering the same email at the same moment: the database unique key decides
            throw new ConflictException("An account with this email already exists");
        }
        return toResponse(jwtService.issue(saved));
    }

    public AuthResponse login(LoginRequest request) {
        String email = normalize(request.email());
        limiter.checkAllowed(email);

        User user = userRepository.findByEmail(email).orElse(null);
        String hashToCheck = user != null ? user.getPasswordHash() : dummyHash;
        boolean passwordOk = passwordEncoder.matches(request.password(), hashToCheck);

        if (user == null || !passwordOk) {
            limiter.recordFailure(email);
            throw new AuthenticationFailedException(BAD_CREDENTIALS);
        }
        limiter.reset(email);
        return toResponse(jwtService.issue(user));
    }

    private static AuthResponse toResponse(JwtService.IssuedToken token) {
        return new AuthResponse(token.token(), "Bearer", token.expiresInSeconds());
    }

    private static String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
