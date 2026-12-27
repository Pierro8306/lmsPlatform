package pierro.lmsPlatform.dto.request.Judge;

import pierro.lmsPlatform.entity.problem.CheckerMode;

import java.util.List;

/**
 * @param language        "cpp" | "python" | "java"
 * @param timeLimitMs     giới hạn thời gian chạy mỗi test (ms)
 * @param memoryLimitKb   giới hạn bộ nhớ mỗi test (KB)
 * @param stopOnFirstFail dừng ngay khi gặp test đầu tiên không AC
 * @param checkerMode     WHITESPACE | TOKEN | STRICT (null tự suy ra: epsilon > 0 -> TOKEN, ngược lại WHITESPACE)
 * @param epsilon         sai số số thực (chỉ áp dụng khi checkerMode = TOKEN; 0 = so token chính xác)
 */
public record JudgeRequest(
        String sourceCode,
        String language,
        int timeLimitMs,
        int memoryLimitKb,
        List<TestCaseData> testCases,
        boolean stopOnFirstFail,
        CheckerMode checkerMode,
        double epsilon) {

    public JudgeRequest {
        checkerMode = CheckerMode.resolve(checkerMode, epsilon);
    }

    public JudgeRequest(String sourceCode,
                        String language,
                        int timeLimitMs,
                        int memoryLimitKb,
                        List<TestCaseData> testCases,
                        boolean stopOnFirstFail,
                        double epsilon) {
        this(sourceCode, language, timeLimitMs, memoryLimitKb, testCases, stopOnFirstFail,
                CheckerMode.resolve(null, epsilon), epsilon);
    }

    public record TestCaseData(long id, String input, String expectedOutput,
                               double scoreWeight, boolean hidden) {}
}
