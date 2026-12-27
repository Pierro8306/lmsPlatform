package pierro.lmsPlatform.chatbox.service;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import pierro.lmsPlatform.chatbox.entity.ChatMessage;
import pierro.lmsPlatform.chatbox.entity.ChatRole;
import pierro.lmsPlatform.chatbox.entity.ChatSession;
import pierro.lmsPlatform.chatbox.repository.ChatMessageRepository;
import pierro.lmsPlatform.chatbox.repository.ChatSessionRepository;
import pierro.lmsPlatform.security.exception.ConflictException;
import pierro.lmsPlatform.security.exception.ResourceNotFoundException;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Tách riêng các thao tác DB ngắn hạn để ChatboxService không giữ transaction/connection
 * trong lúc chờ phản hồi từ LLM.
 */
@Component
@RequiredArgsConstructor
public class ChatboxStore {
    static final String DEFAULT_TITLE = "Cuộc trò chuyện mới";
    private static final int AUTO_TITLE_MAX_CODE_POINTS = 60;

    private final ChatSessionRepository sessionRepository;
    private final ChatMessageRepository messageRepository;

    public record SessionDetail(ChatSession session, List<ChatMessage> messages) {}

    public record SavedExchange(ChatSession session, ChatMessage userMessage, ChatMessage assistantMessage) {}

    @Transactional
    public ChatSession createSession(Long userId, String rawTitle) {
        LocalDateTime now = LocalDateTime.now();
        ChatSession session = new ChatSession();
        session.setUserId(userId);
        session.setTitle(normalizeTitle(rawTitle));
        session.setCreatedAt(now);
        session.setUpdatedAt(now);
        return sessionRepository.save(session);
    }

    @Transactional(readOnly = true)
    public List<ChatSession> listSessions(Long userId) {
        return sessionRepository.findByUserIdOrderByUpdatedAtDescIdDesc(userId);
    }

    @Transactional(readOnly = true)
    public SessionDetail getSessionDetail(Long userId, Long sessionId) {
        ChatSession session = findOwned(userId, sessionId);
        List<ChatMessage> messages = messageRepository.findBySession_IdOrderByIdAsc(sessionId);
        return new SessionDetail(session, messages);
    }

    @Transactional
    public ChatSession renameSession(Long userId, Long sessionId, String rawTitle) {
        ChatSession session = findOwned(userId, sessionId);
        session.setTitle(normalizeTitle(rawTitle));
        session.setUpdatedAt(LocalDateTime.now());
        return session;
    }

    @Transactional
    public void deleteSession(Long userId, Long sessionId) {
        ChatSession session = findOwned(userId, sessionId);
        messageRepository.deleteBySessionId(sessionId);
        sessionRepository.delete(session);
    }

    @Transactional(readOnly = true)
    public List<ChatMessage> loadHistoryForReply(Long userId, Long sessionId,
                                                 int maxHistoryMessages, int maxMessagesPerSession) {
        findOwned(userId, sessionId);
        assertCanAppend(sessionId, maxMessagesPerSession);
        if (maxHistoryMessages <= 0) {
            return List.of();
        }
        List<ChatMessage> recent = new ArrayList<>(
                messageRepository.findBySession_IdOrderByIdDesc(sessionId, PageRequest.of(0, maxHistoryMessages)));
        Collections.reverse(recent);
        return recent;
    }

    @Transactional
    public SavedExchange saveExchange(Long userId, Long sessionId,
                                      String userText, String assistantText,
                                      int maxMessagesPerSession) {
        LocalDateTime now = LocalDateTime.now();
        ChatSession session;
        if (sessionId == null) {
            session = new ChatSession();
            session.setUserId(userId);
            session.setTitle(buildAutoTitle(userText));
            session.setCreatedAt(now);
            session.setUpdatedAt(now);
            session = sessionRepository.save(session);
        } else {
            session = sessionRepository.lockByIdAndUserId(sessionId, userId)
                    .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy cuộc trò chuyện"));
            long count = assertCanAppend(sessionId, maxMessagesPerSession);
            if (count == 0 && DEFAULT_TITLE.equals(session.getTitle())) {
                session.setTitle(buildAutoTitle(userText));
            }
            session.setUpdatedAt(now);
        }

        ChatMessage userMsg = new ChatMessage();
        userMsg.setSession(session);
        userMsg.setRole(ChatRole.USER);
        userMsg.setContent(userText);
        userMsg.setCreatedAt(now);
        userMsg = messageRepository.save(userMsg);

        ChatMessage assistantMsg = new ChatMessage();
        assistantMsg.setSession(session);
        assistantMsg.setRole(ChatRole.ASSISTANT);
        assistantMsg.setContent(assistantText);
        assistantMsg.setCreatedAt(now);
        assistantMsg = messageRepository.save(assistantMsg);

        return new SavedExchange(session, userMsg, assistantMsg);
    }

    private ChatSession findOwned(Long userId, Long sessionId) {
        return sessionRepository.findByIdAndUserId(sessionId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy cuộc trò chuyện"));
    }

    private long assertCanAppend(Long sessionId, int maxMessagesPerSession) {
        long count = messageRepository.countBySession_Id(sessionId);
        if (count + 2 > maxMessagesPerSession) {
            throw new ConflictException(
                    "Cuộc trò chuyện đã đạt giới hạn tin nhắn (" + maxMessagesPerSession
                            + "), vui lòng tạo cuộc trò chuyện mới");
        }
        return count;
    }

    private static String normalizeTitle(String rawTitle) {
        if (rawTitle == null || rawTitle.isBlank()) {
            return DEFAULT_TITLE;
        }
        return rawTitle.trim().replaceAll("\\s+", " ");
    }

    static String buildAutoTitle(String firstMessage) {
        String collapsed = normalizeTitle(firstMessage);
        if (collapsed.codePointCount(0, collapsed.length()) <= AUTO_TITLE_MAX_CODE_POINTS) {
            return collapsed;
        }
        int end = collapsed.offsetByCodePoints(0, AUTO_TITLE_MAX_CODE_POINTS);
        return collapsed.substring(0, end) + "...";
    }
}
