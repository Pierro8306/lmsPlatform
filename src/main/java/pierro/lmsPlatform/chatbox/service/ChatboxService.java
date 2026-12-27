package pierro.lmsPlatform.chatbox.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import pierro.lmsPlatform.chatbox.dto.*;
import pierro.lmsPlatform.chatbox.entity.ChatMessage;
import pierro.lmsPlatform.chatbox.entity.ChatSession;
import pierro.lmsPlatform.security.crypto.IdObfuscator;
import pierro.lmsPlatform.security.exception.BadRequestException;
import pierro.lmsPlatform.security.exception.TooManyRequestsException;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

@Service
public class ChatboxService {
    private static final Duration RATE_WINDOW = Duration.ofMinutes(1);
    private static final int CLEANUP_THRESHOLD = 5_000;
    private static final int HARD_LIMIT = 100_000;

    private final ChatboxStore store;
    private final ChatboxAiClient aiClient;
    private final IdObfuscator ids;
    private final int maxHistoryMessages;
    private final int maxMessagesPerSession;
    private final int maxRequestsPerMinute;

    private final ConcurrentHashMap<Long, WindowCounter> rateCounters = new ConcurrentHashMap<>();

    private record WindowCounter(Instant windowStart, int count) {
        boolean isExpired(Instant now) {
            return !now.isBefore(windowStart.plus(RATE_WINDOW));
        }
    }

    public ChatboxService(
            ChatboxStore store,
            ChatboxAiClient aiClient,
            IdObfuscator ids,
            @Value("${chatbox.history.max-messages:20}") int maxHistoryMessages,
            @Value("${chatbox.session.max-messages:200}") int maxMessagesPerSession,
            @Value("${chatbox.rate-limit.per-minute:20}") int maxRequestsPerMinute) {
        if (maxHistoryMessages < 0) {
            throw new IllegalArgumentException("chatbox.history.max-messages must be >= 0");
        }
        if (maxMessagesPerSession < 2) {
            throw new IllegalArgumentException("chatbox.session.max-messages must be >= 2");
        }
        if (maxRequestsPerMinute < 1) {
            throw new IllegalArgumentException("chatbox.rate-limit.per-minute must be >= 1");
        }
        this.store = store;
        this.aiClient = aiClient;
        this.ids = ids;
        this.maxHistoryMessages = maxHistoryMessages;
        this.maxMessagesPerSession = maxMessagesPerSession;
        this.maxRequestsPerMinute = maxRequestsPerMinute;
    }

    public ChatSessionResponse createSession(Long userId, String title) {
        return toSessionResponse(store.createSession(userId, title));
    }

    public List<ChatSessionResponse> listSessions(Long userId) {
        return store.listSessions(userId).stream()
                .map(this::toSessionResponse)
                .toList();
    }

    public ChatSessionDetailResponse getSessionDetail(Long userId, String sessionIdHash) {
        ChatboxStore.SessionDetail detail = store.getSessionDetail(userId, ids.decode(sessionIdHash));
        return new ChatSessionDetailResponse(
                toSessionResponse(detail.session()),
                detail.messages().stream().map(this::toMessageResponse).toList()
        );
    }

    public ChatSessionResponse renameSession(Long userId, String sessionIdHash, RenameSessionRequest request) {
        return toSessionResponse(store.renameSession(userId, ids.decode(sessionIdHash), request.title()));
    }

    public void deleteSession(Long userId, String sessionIdHash) {
        store.deleteSession(userId, ids.decode(sessionIdHash));
    }

    public ChatReplyResponse sendMessage(Long userId, SendMessageRequest request) {
        if (request == null || request.message() == null || request.message().isBlank()) {
            throw new BadRequestException("Tin nhắn không được để trống");
        }
        checkRateLimit(userId);

        String userText = request.message().trim();
        Long sessionId = (request.sessionId() == null || request.sessionId().isBlank())
                ? null
                : ids.decode(request.sessionId());

        List<ChatMessage> history = sessionId == null
                ? List.of()
                : store.loadHistoryForReply(userId, sessionId, maxHistoryMessages, maxMessagesPerSession);

        // Gọi AI bên ngoài DB transaction để không chiếm connection pool khi chờ phản hồi
        String replyText = aiClient.reply(history, userText);

        ChatboxStore.SavedExchange saved =
                store.saveExchange(userId, sessionId, userText, replyText, maxMessagesPerSession);
        return new ChatReplyResponse(
                toSessionResponse(saved.session()),
                toMessageResponse(saved.userMessage()),
                toMessageResponse(saved.assistantMessage())
        );
    }

    private void checkRateLimit(Long userId) {
        Instant now = Instant.now();
        if (rateCounters.size() > CLEANUP_THRESHOLD) {
            rateCounters.entrySet().removeIf(e -> e.getValue().isExpired(now));
        }
        if (rateCounters.size() >= HARD_LIMIT && !rateCounters.containsKey(userId)) {
            throw new TooManyRequestsException("Hệ thống đang quá tải, vui lòng thử lại sau ít phút");
        }

        AtomicBoolean allowed = new AtomicBoolean(true);
        rateCounters.compute(userId, (k, current) -> {
            if (current == null || current.isExpired(now)) {
                return new WindowCounter(now, 1);
            }
            if (current.count() >= maxRequestsPerMinute) {
                allowed.set(false);
                return current;
            }
            return new WindowCounter(current.windowStart(), current.count() + 1);
        });

        if (!allowed.get()) {
            throw new TooManyRequestsException(
                    "Bạn gửi tin nhắn quá nhanh, tối đa " + maxRequestsPerMinute + " tin/phút");
        }
    }

    private ChatSessionResponse toSessionResponse(ChatSession s) {
        return new ChatSessionResponse(
                ids.encode(s.getId()),
                s.getTitle(),
                s.getCreatedAt(),
                s.getUpdatedAt()
        );
    }

    private ChatMessageResponse toMessageResponse(ChatMessage m) {
        return new ChatMessageResponse(
                ids.encode(m.getId()),
                m.getRole(),
                m.getContent(),
                m.getCreatedAt()
        );
    }
}
