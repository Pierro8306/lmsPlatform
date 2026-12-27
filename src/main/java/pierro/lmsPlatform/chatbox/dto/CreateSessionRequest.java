package pierro.lmsPlatform.chatbox.dto;

import jakarta.validation.constraints.Size;

public record CreateSessionRequest(
        @Size(max = 120, message = "Tiêu đề tối đa 120 ký tự")
        String title) {
}
