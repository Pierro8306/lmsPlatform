package pierro.lmsPlatform.chatbox;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.data.domain.PageRequest;
import pierro.lmsPlatform.chatbox.dto.ChatReplyResponse;
import pierro.lmsPlatform.chatbox.dto.SendMessageRequest;
import pierro.lmsPlatform.chatbox.entity.ChatMessage;
import pierro.lmsPlatform.chatbox.entity.ChatRole;
import pierro.lmsPlatform.chatbox.entity.ChatSession;
import pierro.lmsPlatform.chatbox.repository.ChatMessageRepository;
import pierro.lmsPlatform.chatbox.repository.ChatSessionRepository;
import pierro.lmsPlatform.chatbox.service.ChatboxAiClient;
import pierro.lmsPlatform.chatbox.service.ChatboxService;
import pierro.lmsPlatform.chatbox.service.ChatboxStore;
import pierro.lmsPlatform.security.crypto.IdObfuscator;
import pierro.lmsPlatform.security.exception.ApiException;
import pierro.lmsPlatform.security.exception.BadRequestException;
import pierro.lmsPlatform.security.exception.ConflictException;
import pierro.lmsPlatform.security.exception.ResourceNotFoundException;
import pierro.lmsPlatform.security.exception.TooManyRequestsException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ChatboxServiceTest {

    @Mock private ChatSessionRepository sessionRepository;
    @Mock private ChatMessageRepository messageRepository;
    @Mock private ChatboxAiClient aiClient;

    private IdObfuscator ids;
    private ChatboxStore store;
    private ChatboxService service;

    @BeforeEach
    void setUp() {
        ids = new IdObfuscator("test-salt-chatbox");
        store = new ChatboxStore(sessionRepository, messageRepository);
        service = new ChatboxService(store, aiClient, ids, 20, 4, 2);
    }

    @Test
    void sendMessageCreatesNewSessionWithAutoTitleAndSavesExchange() {
        AtomicLong msgId = new AtomicLong(100L);
        when(sessionRepository.save(any(ChatSession.class))).thenAnswer(inv -> {
            ChatSession s = inv.getArgument(0);
            s.setId(10L);
            return s;
        });
        when(messageRepository.save(any(ChatMessage.class))).thenAnswer(inv -> {
            ChatMessage m = inv.getArgument(0);
            m.setId(msgId.incrementAndGet());
            return m;
        });
        when(aiClient.reply(eq(List.of()), eq("Giải thích đệ quy\nchi tiết"))).thenReturn("Đệ quy là...");

        ChatReplyResponse res = service.sendMessage(7L, new SendMessageRequest(null, "  Giải thích đệ quy\nchi tiết  "));

        assertEquals(ids.encode(10L), res.session().id());
        assertEquals("Giải thích đệ quy chi tiết", res.session().title());
        assertEquals(ChatRole.USER, res.userMessage().role());
        assertEquals("Giải thích đệ quy\nchi tiết", res.userMessage().content());
        assertEquals(ChatRole.ASSISTANT, res.assistantMessage().role());
        assertEquals("Đệ quy là...", res.assistantMessage().content());
        assertTrue(ids.decode(res.userMessage().id()) < ids.decode(res.assistantMessage().id()));
    }

    @Test
    void sendMessageDoesNotSaveWhenAiFails() {
        ChatSession session = session(5L, 7L, "Cuộc trò chuyện mới");
        when(sessionRepository.findByIdAndUserId(5L, 7L)).thenReturn(Optional.of(session));
        when(messageRepository.countBySession_Id(5L)).thenReturn(0L);
        when(messageRepository.findBySession_IdOrderByIdDesc(eq(5L), any(PageRequest.class))).thenReturn(List.of());
        when(aiClient.reply(anyList(), anyString())).thenThrow(new ApiException(502, "AI down"));

        assertThrows(ApiException.class,
                () -> service.sendMessage(7L, new SendMessageRequest(ids.encode(5L), "Xin chào")));

        verify(messageRepository, never()).save(any());
        verify(sessionRepository, never()).save(any());
    }

    @Test
    void loadHistoryReversesDescendingResultsToChronologicalOrder() {
        ChatSession session = session(5L, 7L, "Java");
        ChatMessage m2 = message(2L, session, ChatRole.ASSISTANT, "Trả lời 1");
        ChatMessage m1 = message(1L, session, ChatRole.USER, "Hỏi 1");

        when(sessionRepository.findByIdAndUserId(5L, 7L)).thenReturn(Optional.of(session));
        when(messageRepository.countBySession_Id(5L)).thenReturn(2L);
        when(messageRepository.findBySession_IdOrderByIdDesc(5L, PageRequest.of(0, 20)))
                .thenReturn(List.of(m2, m1));

        List<ChatMessage> history = store.loadHistoryForReply(7L, 5L, 20, 4);
        assertEquals(List.of(m1, m2), history);
    }

    @Test
    void sendMessageEnforcesSessionMessageLimitAndRateLimitAndOwnership() {
        // Ownership check
        when(sessionRepository.findByIdAndUserId(99L, 7L)).thenReturn(Optional.empty());
        assertThrows(ResourceNotFoundException.class,
                () -> service.sendMessage(7L, new SendMessageRequest(ids.encode(99L), "hi")));

        // Session message limit (maxMessagesPerSession = 4)
        ChatSession full = session(5L, 7L, "Full");
        when(sessionRepository.findByIdAndUserId(5L, 7L)).thenReturn(Optional.of(full));
        when(messageRepository.countBySession_Id(5L)).thenReturn(4L);
        assertThrows(ConflictException.class,
                () -> service.sendMessage(7L, new SendMessageRequest(ids.encode(5L), "hi")));

        // Rate limit (maxRequestsPerMinute = 2, đã gọi 2 lần ở trên)
        assertThrows(TooManyRequestsException.class,
                () -> service.sendMessage(7L, new SendMessageRequest(null, "hi again")));

        // Blank message rejected
        assertThrows(BadRequestException.class,
                () -> service.sendMessage(8L, new SendMessageRequest(null, "   ")));
    }

    @Test
    void saveExchangeRejectsSessionDeletedWhileAiWasRunningAndAutoTitlesEmptySession() {
        when(sessionRepository.lockByIdAndUserId(5L, 7L)).thenReturn(Optional.empty());
        assertThrows(ResourceNotFoundException.class,
                () -> store.saveExchange(7L, 5L, "hello", "world", 10));

        ChatSession empty = session(6L, 7L, "Cuộc trò chuyện mới");
        when(sessionRepository.lockByIdAndUserId(6L, 7L)).thenReturn(Optional.of(empty));
        when(messageRepository.countBySession_Id(6L)).thenReturn(0L);
        when(messageRepository.save(any(ChatMessage.class))).thenAnswer(inv -> {
            ChatMessage m = inv.getArgument(0);
            m.setId(m.getRole() == ChatRole.USER ? 1L : 2L);
            return m;
        });

        String longMsg = "Câu hỏi rất dài ".repeat(10);
        ChatboxStore.SavedExchange saved = store.saveExchange(7L, 6L, longMsg, "Trả lời", 10);
        assertTrue(saved.session().getTitle().endsWith("..."));
        assertTrue(saved.session().getTitle().codePointCount(0, saved.session().getTitle().length()) <= 63);
    }

    @Test
    void deleteSessionDeletesMessagesFirst() {
        ChatSession s = session(5L, 7L, "To delete");
        when(sessionRepository.findByIdAndUserId(5L, 7L)).thenReturn(Optional.of(s));

        service.deleteSession(7L, ids.encode(5L));

        InOrder order = inOrder(messageRepository, sessionRepository);
        order.verify(messageRepository).deleteBySessionId(5L);
        order.verify(sessionRepository).delete(s);
    }

    @Test
    @SuppressWarnings("unchecked")
    void aiClientBuildsAlternatingMessagesStartingWithUserAndRejectsBlankReply() {
        ChatClient.Builder builder = mock(ChatClient.Builder.class);
        ChatClient chatClient = mock(ChatClient.class);
        ChatClient.ChatClientRequestSpec requestSpec = mock(ChatClient.ChatClientRequestSpec.class);
        ChatClient.CallResponseSpec callSpec = mock(ChatClient.CallResponseSpec.class);

        when(builder.build()).thenReturn(chatClient);
        when(chatClient.prompt()).thenReturn(requestSpec);
        when(requestSpec.system(anyString())).thenReturn(requestSpec);
        when(requestSpec.messages(anyList())).thenReturn(requestSpec);
        when(requestSpec.call()).thenReturn(callSpec);
        when(callSpec.content()).thenReturn("  Câu trả lời  ");

        ChatboxAiClient client = new ChatboxAiClient(builder, 2);
        ChatSession s = session(1L, 1L, "Test");
        List<ChatMessage> history = List.of(
                message(1L, s, ChatRole.ASSISTANT, "mồ côi ở đầu"),
                message(2L, s, ChatRole.USER, "Hỏi cũ"),
                message(3L, s, ChatRole.ASSISTANT, "Trả lời cũ"),
                message(4L, s, ChatRole.USER, "   ")
        );

        String reply = client.reply(history, "Hỏi mới");
        assertEquals("Câu trả lời", reply);

        ArgumentCaptor<List<Message>> captor = ArgumentCaptor.forClass(List.class);
        verify(requestSpec).messages(captor.capture());
        List<Message> sent = captor.getValue();
        assertEquals(3, sent.size());
        assertInstanceOf(UserMessage.class, sent.get(0));
        assertEquals("Hỏi cũ", sent.get(0).getText());
        assertInstanceOf(AssistantMessage.class, sent.get(1));
        assertEquals("Trả lời cũ", sent.get(1).getText());
        assertInstanceOf(UserMessage.class, sent.get(2));
        assertEquals("Hỏi mới", sent.get(2).getText());

        when(callSpec.content()).thenReturn("   ");
        assertThrows(ApiException.class, () -> client.reply(List.of(), "Hỏi"));
    }

    private static ChatSession session(Long id, Long userId, String title) {
        ChatSession s = new ChatSession();
        s.setId(id);
        s.setUserId(userId);
        s.setTitle(title);
        LocalDateTime now = LocalDateTime.now();
        s.setCreatedAt(now);
        s.setUpdatedAt(now);
        return s;
    }

    private static ChatMessage message(Long id, ChatSession s, ChatRole role, String content) {
        ChatMessage m = new ChatMessage();
        m.setId(id);
        m.setSession(s);
        m.setRole(role);
        m.setContent(content);
        m.setCreatedAt(LocalDateTime.now());
        return m;
    }
}
