package pierro.lmsPlatform.chatbox.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record SendMessageRequest(
        /** Null hoặc rỗng = tự tạo cuộc trò chuyện mới. */
        String sessionId,
        @NotBlank(message = "Tin nhắn không được để trống")
        @Size(max = 4000, message = "Tin nhắn tối đa 4000 ký tự")
        String message) {
}
