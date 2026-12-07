package com.fitshoes.controller;

import com.fitshoes.dto.Dtos.*;
import com.fitshoes.entity.User;
import com.fitshoes.service.AuthService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService auth;

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public AuthResponse register(@Valid @RequestBody RegisterRequest req) {
        return auth.register(req);
    }

    @PostMapping("/login")
    public AuthResponse login(@Valid @RequestBody LoginRequest req) {
        return auth.login(req);
    }

    @PostMapping("/login-google")
    public AuthResponse loginGoogle(@Valid @RequestBody GoogleLoginRequest req) {
        return auth.loginGoogle(req.credential());
    }

    @GetMapping("/me")
    public UserDto me(@AuthenticationPrincipal User user) {
        return auth.me(user.getId());
    }
}
