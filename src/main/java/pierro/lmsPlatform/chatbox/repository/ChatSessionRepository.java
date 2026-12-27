package pierro.lmsPlatform.chatbox.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import pierro.lmsPlatform.chatbox.entity.ChatSession;

import java.util.List;
import java.util.Optional;

public interface ChatSessionRepository extends JpaRepository<ChatSession, Long> {
    List<ChatSession> findByUserIdOrderByUpdatedAtDescIdDesc(Long userId);

    Optional<ChatSession> findByIdAndUserId(Long id, Long userId);

    /** Khóa dòng session khi ghi cặp tin nhắn mới để tuần tự hóa thao tác và chặn ghi vào phiên vừa bị xóa. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from ChatSession s where s.id = :id and s.userId = :userId")
    Optional<ChatSession> lockByIdAndUserId(@Param("id") Long id, @Param("userId") Long userId);
}
