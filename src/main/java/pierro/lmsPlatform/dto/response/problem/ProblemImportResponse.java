package pierro.lmsPlatform.dto.response.problem;

import java.util.List;

public record ProblemImportResponse(
        int total,
        int createdCount,
        int updatedCount,
        List<ImportedProblemItem> problems
) {
    public record ImportedProblemItem(
            String id,
            String slug,
            String title,
            String action,
            int testCaseCount,
            List<String> warnings
    ) {
    }
}
