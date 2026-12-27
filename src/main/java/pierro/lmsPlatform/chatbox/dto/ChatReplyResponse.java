package pierro.lmsPlatform.chatbox.dto;

public record ChatReplyResponse(
        ChatSessionResponse session,
        ChatMessageResponse userMessage,
        ChatMessageResponse assistantMessage) {
}
