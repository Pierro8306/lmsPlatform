package pierro.lmsPlatform.dto.response.problem;

import pierro.lmsPlatform.entity.problem.CheckerMode;

import java.time.LocalDateTime;
import java.util.List;

public record StudentProblemDetail(String id,
                                   String title,
                                   String content,
                                   String difficulty,
                                   int timeLimitMs,
                                   int memoryLimitKb,
                                   LocalDateTime startAt,
                                   LocalDateTime deadline,
                                   boolean open,
                                   Integer maxAttempts,
                                   Integer attemptsUsed,
                                   List<SampleTest> samples,
                                   CheckerMode checkerMode,
                                   double epsilon) {

    public StudentProblemDetail(String id,
                                String title,
                                String content,
                                String difficulty,
                                int timeLimitMs,
                                int memoryLimitKb,
                                LocalDateTime startAt,
                                LocalDateTime deadline,
                                boolean open,
                                Integer maxAttempts,
                                List<SampleTest> samples) {
        this(id, title, content, difficulty, timeLimitMs, memoryLimitKb, startAt, deadline, open, maxAttempts, 0,
                samples, CheckerMode.WHITESPACE, 0.0);
    }

    public StudentProblemDetail(String id,
                                String title,
                                String content,
                                String difficulty,
                                int timeLimitMs,
                                int memoryLimitKb,
                                LocalDateTime startAt,
                                LocalDateTime deadline,
                                boolean open,
                                Integer maxAttempts,
                                Integer attemptsUsed,
                                List<SampleTest> samples) {
        this(id, title, content, difficulty, timeLimitMs, memoryLimitKb, startAt, deadline, open, maxAttempts,
                attemptsUsed, samples, CheckerMode.WHITESPACE, 0.0);
    }

    public record SampleTest(  // dùng để cho học sinh xem đc 2 trường input và output
            String input,
            String expectedOutput
    ) {}
}
