package pierro.lmsPlatform.chatbox.repository;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import pierro.lmsPlatform.chatbox.entity.ChatMessage;

import java.util.List;

public interface ChatMessageRepository extends JpaRepository<ChatMessage, Long> {
    List<ChatMessage> findBySession_IdOrderByIdAsc(Long sessionId);

    List<ChatMessage> findBySession_IdOrderByIdDesc(Long sessionId, Pageable pageable);

    long countBySession_Id(Long sessionId);

    @Modifying
    @Query("delete from ChatMessage m where m.session.id = :sessionId")
    void deleteBySessionId(@Param("sessionId") Long sessionId);
}
