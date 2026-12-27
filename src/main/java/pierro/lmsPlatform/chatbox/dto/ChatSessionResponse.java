package pierro.lmsPlatform.chatbox.dto;

import java.time.LocalDateTime;

public record ChatSessionResponse(
        String id,
        String title,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {
}
