package pierro.lmsPlatform.service.problem;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import pierro.lmsPlatform.dto.response.problem.ProblemImportResponse;
import pierro.lmsPlatform.dto.response.problem.ProblemImportResponse.ImportedProblemItem;
import pierro.lmsPlatform.entity.auth.UserGroup;
import pierro.lmsPlatform.entity.problem.Problem;
import pierro.lmsPlatform.entity.problem.TestCase;
import pierro.lmsPlatform.repository.auth.UserGroupRepository;
import pierro.lmsPlatform.repository.problem.ProblemRepository;
import pierro.lmsPlatform.repository.problem.SubmissionRepository;
import pierro.lmsPlatform.repository.problem.TestCaseRepository;
import pierro.lmsPlatform.security.crypto.IdObfuscator;
import pierro.lmsPlatform.security.exception.ConflictException;
import pierro.lmsPlatform.security.exception.ResourceNotFoundException;
import pierro.lmsPlatform.service.problem.ProblemZipParser.ParsedProblem;
import pierro.lmsPlatform.service.problem.ProblemZipParser.ParsedTestCase;

import java.util.*;

@Service
@RequiredArgsConstructor
public class ProblemImportService {

    private final ProblemZipParser zipParser;
    private final ProblemRepository problemRepository;
    private final TestCaseRepository testCaseRepository;
    private final UserGroupRepository groupRepository;
    private final SubmissionRepository submissionRepository;
    private final IdObfuscator ids;

    private record PlannedImport(ParsedProblem parsed, Problem existing, Set<UserGroup> groups) {
    }

    /**
     * Import toàn bộ bài tập và test case trong file ZIP theo cơ chế all-or-nothing.
     * Nếu có bất kỳ bài tập nào lỗi validate hoặc xung đột dữ liệu, toàn bộ lô sẽ bị từ chối.
     */
    @Transactional
    public ProblemImportResponse importZip(MultipartFile file, boolean overwrite) {
        List<ParsedProblem> parsedProblems = zipParser.parse(file);

        List<String> conflicts = new ArrayList<>();
        List<PlannedImport> plans = new ArrayList<>(parsedProblems.size());

        for (ParsedProblem pp : parsedProblems) {
            Optional<Problem> existingOpt = problemRepository.findBySlug(pp.slug());
            Problem existing = existingOpt.orElse(null);

            if (existing != null) {
                if (!overwrite) {
                    conflicts.add("Slug đã tồn tại: " + pp.slug());
                    continue;
                }
                if (submissionRepository.existsByProblemId(existing.getId())) {
                    conflicts.add("Bài tập '" + pp.slug() + "' đã có bài nộp, không thể ghi đè test case");
                    continue;
                }
                if (problemRepository.existsByTitleAndIdNot(pp.title(), existing.getId())) {
                    conflicts.add("Tiêu đề đã tồn tại ở bài tập khác: " + pp.title());
                    continue;
                }
            } else {
                if (problemRepository.existsByTitle(pp.title())) {
                    conflicts.add("Tiêu đề đã tồn tại: " + pp.title());
                    continue;
                }
            }

            Set<UserGroup> groups = resolveGroups(pp);
            plans.add(new PlannedImport(pp, existing, groups));
        }

        if (!conflicts.isEmpty()) {
            throw new ConflictException(String.join("; ", conflicts));
        }

        List<ImportedProblemItem> items = new ArrayList<>(plans.size());
        int createdCount = 0;
        int updatedCount = 0;

        for (PlannedImport plan : plans) {
            ParsedProblem pp = plan.parsed();
            boolean isUpdate = plan.existing() != null;
            Problem problem = isUpdate ? plan.existing() : new Problem();

            problem.setTitle(pp.title());
            problem.setSlug(pp.slug());
            problem.setContent(pp.content());
            problem.setDifficulty(pp.difficulty());
            problem.setTimeLimitMs(pp.timeLimitMs());
            problem.setMemoryLimitKb(pp.memoryLimitKb());
            problem.setPublished(pp.published());
            problem.setStartAt(pp.startAt());
            problem.setDeadline(pp.deadline());
            problem.setAllowLate(pp.allowLate());
            problem.setMaxAttempts(pp.maxAttempts());
            problem.setCheckerMode(pp.checkerMode());
            problem.setEpsilon(pp.epsilon());

            problem.getGroups().clear();
            problem.getGroups().addAll(plan.groups());

            if (isUpdate) {
                problem.getTestCases().clear();
                problem = problemRepository.saveAndFlush(problem);
            } else {
                problem = problemRepository.save(problem);
            }

            List<TestCase> testCases = new ArrayList<>(pp.testCases().size());
            for (ParsedTestCase ptc : pp.testCases()) {
                TestCase tc = new TestCase();
                tc.setProblem(problem);
                tc.setInputData(ptc.inputData());
                tc.setExpectedOutput(ptc.expectedOutput());
                tc.setHidden(ptc.hidden());
                tc.setScoreWeight(ptc.scoreWeight());
                testCases.add(tc);
            }

            if (!testCases.isEmpty()) {
                List<TestCase> savedCases = testCaseRepository.saveAll(testCases);
                problem.getTestCases().addAll(savedCases);
            }

            String action;
            if (isUpdate) {
                updatedCount++;
                action = "UPDATED";
            } else {
                createdCount++;
                action = "CREATED";
            }

            items.add(new ImportedProblemItem(
                    ids.encode(problem.getId()),
                    problem.getSlug(),
                    problem.getTitle(),
                    action,
                    testCases.size(),
                    pp.warnings()
            ));
        }

        return new ProblemImportResponse(items.size(), createdCount, updatedCount, items);
    }

    private Set<UserGroup> resolveGroups(ParsedProblem pp) {
        Set<UserGroup> resolved = new LinkedHashSet<>();

        for (String gh : pp.groupIds()) {
            if (gh == null || gh.isBlank()) continue;
            Long groupId = ids.decode(gh);
            UserGroup group = groupRepository.findById(groupId)
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "[" + pp.slug() + "] Không tìm thấy nhóm với ID: " + gh));
            resolved.add(group);
        }

        for (String name : pp.groupNames()) {
            if (name == null || name.isBlank()) continue;
            String trimmed = name.trim();
            UserGroup group = groupRepository.findByName(trimmed)
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "[" + pp.slug() + "] Không tìm thấy nhóm: " + trimmed));
            resolved.add(group);
        }

        return resolved;
    }
}
