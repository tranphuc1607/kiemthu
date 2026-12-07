package com.fitshoes.service;

import com.fitshoes.config.AppProperties;
import com.fitshoes.dto.Dtos.*;
import com.fitshoes.entity.AuthProvider;
import com.fitshoes.entity.Role;
import com.fitshoes.entity.User;
import com.fitshoes.repository.UserRepository;
import com.fitshoes.security.JwtService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;

import static com.fitshoes.TestData.assertApiError;
import static com.fitshoes.TestData.user;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/**
 * Kiểm thử hộp trắng AuthService.
 * login(): V(G)=6 -> 6 đường độc lập (P1..P6) + phủ từng điều kiện đơn của (u==null || hash==null || !matches).
 */
@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock UserRepository users;
    @Mock PasswordEncoder encoder;
    @Mock JwtService jwt;
    @Mock GoogleAuthService google;
    @Mock LogService logs;

    final AppProperties props = new AppProperties();
    AuthService service;

    @BeforeEach
    void setUp() {
        props.setAdminEmail("admin@fitshoes.local");
        service = new AuthService(users, encoder, jwt, google, props, logs);
    }

    // ------------------------------------------------------------- register
    @Test
    @DisplayName("register: email đã tồn tại -> 409, không lưu")
    void register_emailExists() {
        when(users.existsByEmail("a@b.com")).thenReturn(true);
        assertApiError(() -> service.register(new RegisterRequest("A", "  A@B.com ", "secret1", null, null)),
                HttpStatus.CONFLICT);
        verify(users, never()).save(any());
    }

    @Test
    @DisplayName("register: email thường -> USER, chuẩn hóa dữ liệu, băm mật khẩu")
    void register_normalUser() {
        when(users.existsByEmail("a@b.com")).thenReturn(false);
        when(encoder.encode("secret1")).thenReturn("HASH");
        when(jwt.generate(any(User.class))).thenReturn("tok");

        AuthResponse res = service.register(new RegisterRequest("  An  ", "  A@B.com ", "secret1", "   ", " 12 Pho "));

        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(users).save(saved.capture());
        User u = saved.getValue();
        assertThat(u.getRole()).isEqualTo(Role.USER);
        assertThat(u.getProvider()).isEqualTo(AuthProvider.LOCAL);
        assertThat(u.getPasswordHash()).isEqualTo("HASH");
        assertThat(u.getName()).isEqualTo("An");
        assertThat(u.getEmail()).isEqualTo("a@b.com");
        assertThat(u.getPhone()).isNull();               // blankToNull nhánh "rỗng"
        assertThat(u.getAddress()).isEqualTo("12 Pho");  // blankToNull nhánh "có chữ"
        assertThat(res.token()).isEqualTo("tok");
        verify(logs).log(eq("AUTH"), eq("register"), eq("a@b.com"), contains("USER"));
    }

    @Test
    @DisplayName("register: trùng ADMIN_EMAIL (không phân biệt hoa thường) -> ADMIN")
    void register_adminEmail() {
        when(users.existsByEmail("admin@fitshoes.local")).thenReturn(false);
        when(encoder.encode(anyString())).thenReturn("H");
        service.register(new RegisterRequest("Ad", "ADMIN@fitshoes.local", "secret1", null, null));
        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(users).save(saved.capture());
        assertThat(saved.getValue().getRole()).isEqualTo(Role.ADMIN);
    }

    @Test
    @DisplayName("register: ADMIN_EMAIL chưa cấu hình -> không ai được tự thành ADMIN")
    void register_adminEmailNotConfigured() {
        props.setAdminEmail("");
        when(users.existsByEmail("x@y.com")).thenReturn(false);
        when(encoder.encode(anyString())).thenReturn("H");
        service.register(new RegisterRequest("X", "x@y.com", "secret1", null, null));
        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(users).save(saved.capture());
        assertThat(saved.getValue().getRole()).isEqualTo(Role.USER);
    }

    // ------------------------------------------------------------- login (6 đường độc lập)
    @Test
    @DisplayName("login P1: không có user -> 401")
    void login_userNotFound() {
        when(users.findByEmail("u@x.com")).thenReturn(Optional.empty());
        assertApiError(() -> service.login(new LoginRequest("U@x.com", "pw")), HttpStatus.UNAUTHORIZED);
        verify(logs).log("AUTH", "login_failed", "u@x.com", null);
        verifyNoInteractions(encoder, jwt);
    }

    @Test
    @DisplayName("login P2: tài khoản Google (passwordHash null) -> 401, không gọi encoder")
    void login_googleAccountWithoutPassword() {
        User u = user(1L, "u@x.com", Role.USER);
        u.setPasswordHash(null);
        when(users.findByEmail("u@x.com")).thenReturn(Optional.of(u));
        assertApiError(() -> service.login(new LoginRequest("u@x.com", "pw")), HttpStatus.UNAUTHORIZED);
        verifyNoInteractions(encoder);
    }

    @Test
    @DisplayName("login P3: sai mật khẩu -> 401, không phát token (AT-02)")
    void login_wrongPassword() {
        User u = user(1L, "u@x.com", Role.USER);
        u.setPasswordHash("HASH");
        when(users.findByEmail("u@x.com")).thenReturn(Optional.of(u));
        when(encoder.matches("bad", "HASH")).thenReturn(false);
        assertApiError(() -> service.login(new LoginRequest("u@x.com", "bad")), HttpStatus.UNAUTHORIZED);
        verifyNoInteractions(jwt);
    }

    @Test
    @DisplayName("login P4: đúng mật khẩu, không phải email admin -> trả token, giữ nguyên role")
    void login_success_notAdminEmail() {
        User u = user(1L, "u@x.com", Role.USER);
        u.setPasswordHash("HASH");
        when(users.findByEmail("u@x.com")).thenReturn(Optional.of(u));
        when(encoder.matches("pw", "HASH")).thenReturn(true);
        when(jwt.generate(u)).thenReturn("tok");

        AuthResponse res = service.login(new LoginRequest("u@x.com", "pw"));

        assertThat(res.token()).isEqualTo("tok");
        assertThat(res.user().role()).isEqualTo("USER");
        assertThat(res.user()).hasFieldOrPropertyWithValue("email", "u@x.com");
    }

    @Test
    @DisplayName("login P5: email admin nhưng đã là ADMIN -> không đổi")
    void login_adminEmail_alreadyAdmin() {
        User u = user(2L, "admin@fitshoes.local", Role.ADMIN);
        u.setPasswordHash("HASH");
        when(users.findByEmail("admin@fitshoes.local")).thenReturn(Optional.of(u));
        when(encoder.matches("pw", "HASH")).thenReturn(true);
        when(jwt.generate(u)).thenReturn("tok");
        assertThat(service.login(new LoginRequest("admin@fitshoes.local", "pw")).user().role()).isEqualTo("ADMIN");
    }

    @Test
    @DisplayName("login P6: email admin nhưng role USER -> được nâng lên ADMIN")
    void login_adminEmail_promoted() {
        User u = user(2L, "admin@fitshoes.local", Role.USER);
        u.setPasswordHash("HASH");
        when(users.findByEmail("admin@fitshoes.local")).thenReturn(Optional.of(u));
        when(encoder.matches("pw", "HASH")).thenReturn(true);
        when(jwt.generate(u)).thenReturn("tok");
        service.login(new LoginRequest("admin@fitshoes.local", "pw"));
        assertThat(u.getRole()).isEqualTo(Role.ADMIN);
    }

    // ------------------------------------------------------------- loginGoogle
    @Test
    @DisplayName("loginGoogle: user mới -> tạo tài khoản GOOGLE, USER, có avatar")
    void loginGoogle_newUser() {
        when(google.verify("cred")).thenReturn(new GoogleAuthService.GoogleProfile("g@x.com", "G", "http://pic"));
        when(users.findByEmail("g@x.com")).thenReturn(Optional.empty());
        when(jwt.generate(any(User.class))).thenReturn("tok");

        AuthResponse res = service.loginGoogle("cred");

        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(users).save(saved.capture());
        assertThat(saved.getValue().getProvider()).isEqualTo(AuthProvider.GOOGLE);
        assertThat(saved.getValue().getRole()).isEqualTo(Role.USER);
        assertThat(saved.getValue().getAvatar()).isEqualTo("http://pic");
        assertThat(saved.getValue().getPasswordHash()).isNull();
        assertThat(res.token()).isEqualTo("tok");
        verify(logs).log(eq("AUTH"), eq("register_google"), eq("g@x.com"), any());
    }

    @Test
    @DisplayName("loginGoogle: user mới có email admin -> ADMIN")
    void loginGoogle_newUser_adminEmail() {
        when(google.verify("cred")).thenReturn(new GoogleAuthService.GoogleProfile("admin@fitshoes.local", "A", null));
        when(users.findByEmail("admin@fitshoes.local")).thenReturn(Optional.empty());
        service.loginGoogle("cred");
        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(users).save(saved.capture());
        assertThat(saved.getValue().getRole()).isEqualTo(Role.ADMIN);
    }

    @Test
    @DisplayName("loginGoogle: user đã có, không phải admin -> không tạo mới")
    void loginGoogle_existingUser() {
        User u = user(3L, "g@x.com", Role.USER);
        when(google.verify("cred")).thenReturn(new GoogleAuthService.GoogleProfile("g@x.com", "G", null));
        when(users.findByEmail("g@x.com")).thenReturn(Optional.of(u));
        service.loginGoogle("cred");
        verify(users, never()).save(any());
        assertThat(u.getRole()).isEqualTo(Role.USER);
    }

    @Test
    @DisplayName("loginGoogle: user đã có, email admin, đã là ADMIN -> không đổi (vế role != ADMIN sai)")
    void loginGoogle_existingAdmin_alreadyAdmin() {
        User u = user(3L, "admin@fitshoes.local", Role.ADMIN);
        when(google.verify("cred")).thenReturn(new GoogleAuthService.GoogleProfile("admin@fitshoes.local", "A", null));
        when(users.findByEmail("admin@fitshoes.local")).thenReturn(Optional.of(u));
        service.loginGoogle("cred");
        assertThat(u.getRole()).isEqualTo(Role.ADMIN);
        verify(users, never()).save(any());
    }

    @Test
    @DisplayName("loginGoogle: user đã có với email admin -> nâng ADMIN")
    void loginGoogle_existingUser_promoted() {
        User u = user(3L, "admin@fitshoes.local", Role.USER);
        when(google.verify("cred")).thenReturn(new GoogleAuthService.GoogleProfile("admin@fitshoes.local", "A", null));
        when(users.findByEmail("admin@fitshoes.local")).thenReturn(Optional.of(u));
        service.loginGoogle("cred");
        assertThat(u.getRole()).isEqualTo(Role.ADMIN);
    }

    // ------------------------------------------------------------- updateProfile
    @Test
    @DisplayName("updateProfile: không tìm thấy user -> 404")
    void updateProfile_notFound() {
        when(users.findById(9L)).thenReturn(Optional.empty());
        assertApiError(() -> service.updateProfile(9L, new ProfileRequest("A", null, null, null, null)), HttpStatus.NOT_FOUND);
    }

    @Test
    @DisplayName("updateProfile: name rỗng giữ nguyên; phone/address null giữ nguyên")
    void updateProfile_keepsFieldsWhenAbsent() {
        User u = user(1L, "u@x.com", Role.USER);
        u.setPhone("111");
        u.setAddress("old");
        when(users.findById(1L)).thenReturn(Optional.of(u));
        service.updateProfile(1L, new ProfileRequest("   ", null, null, null, null));
        assertThat(u.getName()).isEqualTo("Nguyen Van 1");
        assertThat(u.getPhone()).isEqualTo("111");
        assertThat(u.getAddress()).isEqualTo("old");
    }

    @Test
    @DisplayName("updateProfile: có giá trị thì cập nhật, chuỗi rỗng thì xóa (null)")
    void updateProfile_updatesAndClears() {
        User u = user(1L, "u@x.com", Role.USER);
        u.setPhone("111");
        when(users.findById(1L)).thenReturn(Optional.of(u));
        service.updateProfile(1L, new ProfileRequest(" Moi ", "", "Dia chi moi", null, null));
        assertThat(u.getName()).isEqualTo("Moi");
        assertThat(u.getPhone()).isNull();
        assertThat(u.getAddress()).isEqualTo("Dia chi moi");
    }

    @Test
    @DisplayName("updateProfile: đổi mật khẩu thiếu mật khẩu hiện tại -> 400")
    void updateProfile_passwordChange_missingCurrent() {
        User u = user(1L, "u@x.com", Role.USER);
        u.setPasswordHash("OLD");
        when(users.findById(1L)).thenReturn(Optional.of(u));
        assertApiError(() -> service.updateProfile(1L, new ProfileRequest(null, null, null, null, "newpass")),
                HttpStatus.BAD_REQUEST);
        assertThat(u.getPasswordHash()).isEqualTo("OLD");
    }

    @Test
    @DisplayName("updateProfile: đổi mật khẩu sai mật khẩu hiện tại -> 400")
    void updateProfile_passwordChange_wrongCurrent() {
        User u = user(1L, "u@x.com", Role.USER);
        u.setPasswordHash("OLD");
        when(users.findById(1L)).thenReturn(Optional.of(u));
        when(encoder.matches("wrong", "OLD")).thenReturn(false);
        assertApiError(() -> service.updateProfile(1L, new ProfileRequest(null, null, null, "wrong", "newpass")),
                HttpStatus.BAD_REQUEST);
        assertThat(u.getPasswordHash()).isEqualTo("OLD");
    }

    @Test
    @DisplayName("updateProfile: đổi mật khẩu đúng mật khẩu hiện tại -> băm mật khẩu mới + log")
    void updateProfile_passwordChange_ok() {
        User u = user(1L, "u@x.com", Role.USER);
        u.setPasswordHash("OLD");
        when(users.findById(1L)).thenReturn(Optional.of(u));
        when(encoder.matches("old", "OLD")).thenReturn(true);
        when(encoder.encode("newpass")).thenReturn("NEW");
        service.updateProfile(1L, new ProfileRequest(null, null, null, "old", "newpass"));
        assertThat(u.getPasswordHash()).isEqualTo("NEW");
        verify(logs).log("AUTH", "change_password", "u@x.com", null);
    }

    @Test
    @DisplayName("updateProfile: tài khoản Google (chưa có mật khẩu) đặt mật khẩu không cần mật khẩu cũ")
    void updateProfile_googleUserSetsPassword() {
        User u = user(1L, "u@x.com", Role.USER);
        u.setPasswordHash(null);
        when(users.findById(1L)).thenReturn(Optional.of(u));
        when(encoder.encode("newpass")).thenReturn("NEW");
        service.updateProfile(1L, new ProfileRequest(null, null, null, null, "newpass"));
        assertThat(u.getPasswordHash()).isEqualTo("NEW");
    }

    // ------------------------------------------------------------- me / avatar
    @Test
    @DisplayName("me: user không còn tồn tại -> 401")
    void me_notFound() {
        when(users.findById(1L)).thenReturn(Optional.empty());
        assertApiError(() -> service.me(1L), HttpStatus.UNAUTHORIZED);
    }

    @Test
    @DisplayName("me / updateAvatar: thành công")
    void me_and_avatar() {
        User u = user(1L, "u@x.com", Role.USER);
        when(users.findById(1L)).thenReturn(Optional.of(u));
        assertThat(service.me(1L).email()).isEqualTo("u@x.com");
        assertThat(service.updateAvatar(1L, "/uploads/avatars/a.png").avatar()).isEqualTo("/uploads/avatars/a.png");
    }

    @Test
    @DisplayName("updateAvatar: không tìm thấy -> 404")
    void updateAvatar_notFound() {
        when(users.findById(1L)).thenReturn(Optional.empty());
        assertApiError(() -> service.updateAvatar(1L, "x"), HttpStatus.NOT_FOUND);
    }

    @Test
    @DisplayName("normalizeEmail: null -> rỗng; trim + lower-case")
    void normalizeEmail() {
        assertThat(AuthService.normalizeEmail(null)).isEmpty();
        assertThat(AuthService.normalizeEmail("  AbC@X.Com ")).isEqualTo("abc@x.com");
    }
}
