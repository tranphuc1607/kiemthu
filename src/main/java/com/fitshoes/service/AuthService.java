package com.fitshoes.service;

import com.fitshoes.config.AppProperties;
import com.fitshoes.dto.Dtos.*;
import com.fitshoes.entity.AuthProvider;
import com.fitshoes.entity.Role;
import com.fitshoes.entity.User;
import com.fitshoes.exception.ApiException;
import com.fitshoes.repository.UserRepository;
import com.fitshoes.security.JwtService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.Locale;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final JwtService jwt;
    private final GoogleAuthService google;
    private final AppProperties props;
    private final LogService logs;

    public static String normalizeEmail(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }

    private boolean isAdminEmail(String email) {
        String admin = props.getAdminEmail();
        return StringUtils.hasText(admin) && normalizeEmail(admin).equals(email);
    }

    @Transactional
    public AuthResponse register(RegisterRequest r) {
        String email = normalizeEmail(r.email());
        if (users.existsByEmail(email)) {
            throw ApiException.conflict("Email đã được sử dụng");
        }
        User u = new User();
        u.setName(r.name().trim());
        u.setEmail(email);
        u.setPasswordHash(encoder.encode(r.password()));
        u.setPhone(blankToNull(r.phone()));
        u.setAddress(blankToNull(r.address()));
        u.setRole(isAdminEmail(email) ? Role.ADMIN : Role.USER);
        u.setProvider(AuthProvider.LOCAL);
        users.save(u);
        logs.log("AUTH", "register", email, "role=" + u.getRole());
        return new AuthResponse(jwt.generate(u), UserDto.of(u));
    }

    @Transactional
    public AuthResponse login(LoginRequest r) {
        String email = normalizeEmail(r.email());
        User u = users.findByEmail(email).orElse(null);
        if (u == null || u.getPasswordHash() == null || !encoder.matches(r.password(), u.getPasswordHash())) {
            logs.log("AUTH", "login_failed", email, null);
            throw ApiException.unauthorized("Email hoặc mật khẩu không đúng");
        }
        if (isAdminEmail(email) && u.getRole() != Role.ADMIN) {
            u.setRole(Role.ADMIN);
        }
        logs.log("AUTH", "login", email, null);
        return new AuthResponse(jwt.generate(u), UserDto.of(u));
    }

    @Transactional
    public AuthResponse loginGoogle(String credential) {
        GoogleAuthService.GoogleProfile profile = google.verify(credential);
        User u = users.findByEmail(profile.email()).orElse(null);
        if (u == null) {
            u = new User();
            u.setName(profile.name());
            u.setEmail(profile.email());
            u.setAvatar(profile.picture());
            u.setProvider(AuthProvider.GOOGLE);
            u.setRole(isAdminEmail(profile.email()) ? Role.ADMIN : Role.USER);
            users.save(u);
            logs.log("AUTH", "register_google", u.getEmail(), null);
        } else if (isAdminEmail(profile.email()) && u.getRole() != Role.ADMIN) {
            u.setRole(Role.ADMIN);
        }
        logs.log("AUTH", "login_google", u.getEmail(), null);
        return new AuthResponse(jwt.generate(u), UserDto.of(u));
    }

    @Transactional
    public UserDto updateProfile(Long userId, ProfileRequest r) {
        User u = users.findById(userId).orElseThrow(() -> ApiException.notFound("Không tìm thấy người dùng"));
        if (StringUtils.hasText(r.name())) u.setName(r.name().trim());
        if (r.phone() != null) u.setPhone(blankToNull(r.phone()));
        if (r.address() != null) u.setAddress(blankToNull(r.address()));
        if (StringUtils.hasText(r.newPassword())) {
            if (u.getPasswordHash() != null
                    && (r.currentPassword() == null || !encoder.matches(r.currentPassword(), u.getPasswordHash()))) {
                throw ApiException.badRequest("Mật khẩu hiện tại không đúng");
            }
            u.setPasswordHash(encoder.encode(r.newPassword()));
            logs.log("AUTH", "change_password", u.getEmail(), null);
        }
        return UserDto.of(u);
    }

    @Transactional
    public UserDto updateAvatar(Long userId, String avatarUrl) {
        User u = users.findById(userId).orElseThrow(() -> ApiException.notFound("Không tìm thấy người dùng"));
        u.setAvatar(avatarUrl);
        return UserDto.of(u);
    }

    @Transactional(readOnly = true)
    public UserDto me(Long userId) {
        return users.findById(userId).map(UserDto::of)
                .orElseThrow(() -> ApiException.unauthorized("Tài khoản không còn tồn tại"));
    }

    private static String blankToNull(String s) {
        return StringUtils.hasText(s) ? s.trim() : null;
    }
}
