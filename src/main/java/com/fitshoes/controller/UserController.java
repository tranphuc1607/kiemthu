package com.fitshoes.controller;

import com.fitshoes.dto.Dtos.*;
import com.fitshoes.entity.User;
import com.fitshoes.service.AuthService;
import com.fitshoes.service.FileStorageService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class UserController {

    private final AuthService auth;
    private final FileStorageService files;

    @PutMapping("/profile")
    public UserDto updateProfile(@AuthenticationPrincipal User user, @Valid @RequestBody ProfileRequest req) {
        return auth.updateProfile(user.getId(), req);
    }

    @PostMapping("/profile/avatar")
    public UserDto uploadAvatar(@AuthenticationPrincipal User user, @RequestParam("file") MultipartFile file) {
        String url = files.storeImage(file, "avatars");
        String old = user.getAvatar();
        UserDto dto = auth.updateAvatar(user.getId(), url);
        files.deleteQuietly(old);
        return dto;
    }
}
