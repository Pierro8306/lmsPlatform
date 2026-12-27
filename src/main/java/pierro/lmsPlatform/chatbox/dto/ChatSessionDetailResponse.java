package pierro.lmsPlatform.chatbox.dto;

import java.util.List;

public record ChatSessionDetailResponse(
        ChatSessionResponse session,
        List<ChatMessageResponse> messages) {
}
