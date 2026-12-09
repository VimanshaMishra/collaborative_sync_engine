package com.collab.service;

import com.collab.dto.auth.AuthResponse;
import com.collab.dto.auth.LoginRequest;
import com.collab.dto.auth.RegisterRequest;
import com.collab.dto.auth.UserResponse;
import com.collab.entity.RefreshToken;
import com.collab.entity.User;
import com.collab.exception.ConflictException;
import com.collab.exception.UnauthorizedException;
import com.collab.repository.UserRepository;
import com.collab.security.JwtService;
import com.collab.security.TokenService;
import com.collab.security.UserPrincipal;
import com.collab.util.AvatarColors;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.UUID;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final TokenService tokenService;

    public AuthService(UserRepository userRepository,
                       PasswordEncoder passwordEncoder,
                       JwtService jwtService,
                       TokenService tokenService) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.tokenService = tokenService;
    }

    @Transactional
    public AuthResponse register(RegisterRequest request) {
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        String username = request.username().trim();
        if (userRepository.existsByEmailIgnoreCase(email)) {
            throw new ConflictException("An account with this email already exists");
        }
        if (userRepository.existsByUsernameIgnoreCase(username)) {
            throw new ConflictException("This username is already taken");
        }
        UUID id = UUID.randomUUID();
        User user = new User(
                id,
                email,
                username,
                request.displayName().trim(),
                passwordEncoder.encode(request.password()),
                AvatarColors.forId(id));
        userRepository.save(user);
        return issueTokens(user);
    }

    @Transactional
    public AuthResponse login(LoginRequest request) {
        User user = userRepository
                .findByEmailIgnoreCaseOrUsernameIgnoreCase(request.identifier().trim(), request.identifier().trim())
                .orElseThrow(() -> new UnauthorizedException("Invalid credentials"));
        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new UnauthorizedException("Invalid credentials");
        }
        return issueTokens(user);
    }

    @Transactional
    public AuthResponse refresh(String rawRefreshToken) {
        RefreshToken consumed = tokenService.consume(rawRefreshToken);
        User user = consumed.getUser();
        return issueTokens(user);
    }

    @Transactional
    public void logout(String rawRefreshToken) {
        tokenService.revoke(rawRefreshToken);
    }

    @Transactional(readOnly = true)
    public UserResponse me(UserPrincipal principal) {
        User user = userRepository.findById(principal.id())
                .orElseThrow(() -> new UnauthorizedException("User no longer exists"));
        return UserResponse.from(user);
    }

    private AuthResponse issueTokens(User user) {
        String accessToken = jwtService.createAccessToken(user);
        String refreshToken = tokenService.issue(user);
        return new AuthResponse(accessToken, refreshToken, jwtService.accessTokenTtlSeconds(), UserResponse.from(user));
    }
}
