package pierro.lmsPlatform.chatbox.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import pierro.lmsPlatform.chatbox.dto.CreateSessionRequest;
import pierro.lmsPlatform.chatbox.dto.RenameSessionRequest;
import pierro.lmsPlatform.chatbox.dto.SendMessageRequest;
import pierro.lmsPlatform.chatbox.service.ChatboxService;
import pierro.lmsPlatform.dto.response.ResponseObject;

@RestController
@RequestMapping("/api/common/chatbox")
@RequiredArgsConstructor
public class ChatboxController {
    private final ChatboxService chatboxService;

    @PostMapping("/sessions")
    public ResponseEntity<ResponseObject> createSession(
            @AuthenticationPrincipal Long userId,
            @Valid @RequestBody(required = false) CreateSessionRequest request) {
        return ResponseObject.ok(
                "Tạo cuộc trò chuyện thành công",
                chatboxService.createSession(userId, request == null ? null : request.title())
        );
    }

    @GetMapping("/sessions")
    public ResponseEntity<ResponseObject> listSessions(
            @AuthenticationPrincipal Long userId) {
        return ResponseObject.ok(
                "Lấy danh sách cuộc trò chuyện thành công",
                chatboxService.listSessions(userId)
        );
    }

    @GetMapping("/sessions/{sessionId}")
    public ResponseEntity<ResponseObject> getSessionDetail(
            @AuthenticationPrincipal Long userId,
            @PathVariable String sessionId) {
        return ResponseObject.ok(
                "Lấy chi tiết cuộc trò chuyện thành công",
                chatboxService.getSessionDetail(userId, sessionId)
        );
    }

    @PutMapping("/sessions/{sessionId}")
    public ResponseEntity<ResponseObject> renameSession(
            @AuthenticationPrincipal Long userId,
            @PathVariable String sessionId,
            @Valid @RequestBody RenameSessionRequest request) {
        return ResponseObject.ok(
                "Đổi tên cuộc trò chuyện thành công",
                chatboxService.renameSession(userId, sessionId, request)
        );
    }

    @DeleteMapping("/sessions/{sessionId}")
    public ResponseEntity<ResponseObject> deleteSession(
            @AuthenticationPrincipal Long userId,
            @PathVariable String sessionId) {
        chatboxService.deleteSession(userId, sessionId);
        return ResponseObject.ok("Xoá cuộc trò chuyện thành công");
    }

    @PostMapping("/messages")
    public ResponseEntity<ResponseObject> sendMessage(
            @AuthenticationPrincipal Long userId,
            @Valid @RequestBody SendMessageRequest request) {
        return ResponseObject.ok(
                "Gửi tin nhắn thành công",
                chatboxService.sendMessage(userId, request)
        );
    }
}
