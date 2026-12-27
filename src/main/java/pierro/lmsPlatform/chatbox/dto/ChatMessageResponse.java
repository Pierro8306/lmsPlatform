package pierro.lmsPlatform.chatbox.dto;

import pierro.lmsPlatform.chatbox.entity.ChatRole;

import java.time.LocalDateTime;

public record ChatMessageResponse(
        String id,
        ChatRole role,
        String content,
        LocalDateTime createdAt) {
}
