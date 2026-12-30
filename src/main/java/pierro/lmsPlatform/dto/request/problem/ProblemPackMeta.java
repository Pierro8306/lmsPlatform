package pierro.lmsPlatform.dto.request.problem;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import pierro.lmsPlatform.entity.problem.CheckerMode;

import java.util.List;

/**
 * Cấu trúc file meta.json trong mỗi thư mục bài tập khi import bằng file ZIP.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ProblemPackMeta(
        String title,
        String slug,
        String content,
        String difficulty,
        Integer timeLimitMs,
        Integer memoryLimitKb,
        Boolean published,
        String startAt,
        String deadline,
        Boolean allowLate,
        Integer maxAttempts,
        List<String> groupIds,
        List<String> groupNames,
        CheckerMode checkerMode,
        Double epsilon
) {
}
