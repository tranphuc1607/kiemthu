package com.fitshoes.controller;

import com.fitshoes.dto.Dtos.*;
import com.fitshoes.entity.User;
import com.fitshoes.service.ChatService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/chat")
@RequiredArgsConstructor
public class ChatController {

    private final ChatService chat;

    @PostMapping
    public ChatResponse send(@AuthenticationPrincipal User user, @Valid @RequestBody ChatRequest req,
                             HttpServletRequest http) {
        // Người đã đăng nhập: khóa theo id thật (không cho client giả mạo userId để đọc lịch sử người khác)
        String key;
        if (user != null) {
            key = "u:" + user.getId();
        } else if (req.userId() != null && !req.userId().isBlank()) {
            key = "g:" + req.userId().trim();
        } else {
            key = "ip:" + http.getRemoteAddr();
        }
        return new ChatResponse(chat.chat(key, req.message().trim()));
    }
}
