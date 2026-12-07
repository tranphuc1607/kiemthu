package com.fitshoes.security;

import com.fitshoes.entity.Role;
import com.fitshoes.entity.User;
import com.fitshoes.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Optional;

import static com.fitshoes.TestData.user;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/** Kiểm thử hộp trắng JwtAuthFilter.doFilterInternal: V(G)=6 (header null, Bearer, đã xác thực, id null, user có/không). */
@ExtendWith(MockitoExtension.class)
class JwtAuthFilterTest {

    @Mock JwtService jwt;
    @Mock UserRepository users;
    JwtAuthFilter filter;

    @BeforeEach
    void setUp() {
        filter = new JwtAuthFilter(jwt, users);
        SecurityContextHolder.clearContext();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private MockFilterChain run(String authorization) throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/me");
        if (authorization != null) req.addHeader("Authorization", authorization);
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(req, new MockHttpServletResponse(), chain);
        return chain;
    }

    @Test
    @DisplayName("không có header -> không xác thực, vẫn đi tiếp chuỗi filter")
    void noHeader() throws Exception {
        MockFilterChain chain = run(null);
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        assertThat(chain.getRequest()).isNotNull();
        verifyNoInteractions(jwt, users);
    }

    @Test
    @DisplayName("header không phải Bearer (Basic) -> bỏ qua")
    void notBearer() throws Exception {
        run("Basic abc");
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        verifyNoInteractions(jwt, users);
    }

    @Test
    @DisplayName("đã có xác thực sẵn trong context -> không parse token nữa")
    void alreadyAuthenticated() throws Exception {
        Authentication existing = new TestingAuthenticationToken("someone", "pw", "ROLE_USER");
        SecurityContextHolder.getContext().setAuthentication(existing);
        run("Bearer tok");
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isSameAs(existing);
        verifyNoInteractions(jwt, users);
    }

    @Test
    @DisplayName("token không hợp lệ (parse trả null) -> không xác thực, không truy vấn DB")
    void invalidToken() throws Exception {
        when(jwt.parseUserId("bad")).thenReturn(null);
        run("Bearer bad");
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        verifyNoInteractions(users);
    }

    @Test
    @DisplayName("token hợp lệ nhưng user đã bị xóa -> không xác thực")
    void userDeleted() throws Exception {
        when(jwt.parseUserId("tok")).thenReturn(5L);
        when(users.findById(5L)).thenReturn(Optional.empty());
        MockFilterChain chain = run("Bearer tok");
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        assertThat(chain.getRequest()).isNotNull();
    }

    @Test
    @DisplayName("token hợp lệ + user tồn tại -> principal là user, quyền lấy từ DB (ROLE_ADMIN)")
    void validToken() throws Exception {
        User admin = user(5L, "a@x.com", Role.ADMIN);
        when(jwt.parseUserId("tok")).thenReturn(5L);
        when(users.findById(5L)).thenReturn(Optional.of(admin));
        run("Bearer   tok  ");           // khoảng trắng thừa được trim
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        assertThat(auth).isNotNull();
        assertThat(auth.getPrincipal()).isSameAs(admin);
        assertThat(auth.getAuthorities()).extracting("authority").containsExactly("ROLE_ADMIN");
    }
}
