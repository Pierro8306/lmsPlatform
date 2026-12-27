package pierro.lmsPlatform.chatbox.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RenameSessionRequest(
        @NotBlank(message = "Tiêu đề không được để trống")
        @Size(max = 120, message = "Tiêu đề tối đa 120 ký tự")
        String title) {
}
