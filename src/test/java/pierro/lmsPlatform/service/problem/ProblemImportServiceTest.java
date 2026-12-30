package pierro.lmsPlatform.service.problem;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;
import pierro.lmsPlatform.dto.response.problem.ProblemImportResponse;
import pierro.lmsPlatform.entity.auth.UserGroup;
import pierro.lmsPlatform.entity.problem.CheckerMode;
import pierro.lmsPlatform.entity.problem.Problem;
import pierro.lmsPlatform.entity.problem.TestCase;
import pierro.lmsPlatform.repository.auth.UserGroupRepository;
import pierro.lmsPlatform.repository.problem.ProblemRepository;
import pierro.lmsPlatform.repository.problem.SubmissionRepository;
import pierro.lmsPlatform.repository.problem.TestCaseRepository;
import pierro.lmsPlatform.security.crypto.IdObfuscator;
import pierro.lmsPlatform.security.exception.ConflictException;
import pierro.lmsPlatform.security.exception.ResourceNotFoundException;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ProblemImportServiceTest {

    @Mock private ProblemRepository problemRepository;
    @Mock private TestCaseRepository testCaseRepository;
    @Mock private UserGroupRepository groupRepository;
    @Mock private SubmissionRepository submissionRepository;

    private IdObfuscator ids;
    private ProblemImportService importService;

    @BeforeEach
    void setUp() {
        ids = new IdObfuscator("test-salt-import");
        importService = new ProblemImportService(
                new ProblemZipParser(),
                problemRepository,
                testCaseRepository,
                groupRepository,
                submissionRepository,
                ids
        );
    }

    @Test
    @SuppressWarnings("unchecked")
    void importsNewProblemWithTestCasesAndGroupsInOrder() throws IOException {
        UserGroup groupById = new UserGroup();
        groupById.setId(10L);
        groupById.setName("SE101");

        UserGroup groupByName = new UserGroup();
        groupByName.setId(20L);
        groupByName.setName("SE102");

        String groupIdHash = ids.encode(10L);
        Map<String, String> entries = new LinkedHashMap<>();
        entries.put("sum-two/meta.json", """
                {
                  "title": "Tổng hai số",
                  "slug": "sum-two",
                  "difficulty": "EASY",
                  "published": true,
                  "groupIds": ["%s"],
                  "groupNames": ["SE102"]
                }
                """.formatted(groupIdHash));
        entries.put("sum-two/content.md", "Nhập a, b. In a + b.");
        entries.put("sum-two/testcases/01.in", "1 2\n");
        entries.put("sum-two/testcases/01.out", "3\n");
        entries.put("sum-two/testcases/02.in", "10 20\n");
        entries.put("sum-two/testcases/02.out", "30\n");
        entries.put("sum-two/testcases/manifest.json", """
                [
                  { "name": "01", "hidden": false, "scoreWeight": 1.0 },
                  { "name": "02", "hidden": true, "scoreWeight": 3.0 }
                ]
                """);

        when(problemRepository.findBySlug("sum-two")).thenReturn(Optional.empty());
        when(problemRepository.existsByTitle("Tổng hai số")).thenReturn(false);
        when(groupRepository.findById(10L)).thenReturn(Optional.of(groupById));
        when(groupRepository.findByName("SE102")).thenReturn(Optional.of(groupByName));

        AtomicLong idGen = new AtomicLong(100L);
        when(problemRepository.save(any(Problem.class))).thenAnswer(inv -> {
            Problem p = inv.getArgument(0);
            p.setId(idGen.incrementAndGet());
            return p;
        });
        when(testCaseRepository.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));

        ProblemImportResponse response = importService.importZip(zipFile("pack.zip", entries), false);

        assertEquals(1, response.total());
        assertEquals(1, response.createdCount());
        assertEquals(0, response.updatedCount());
        assertEquals("CREATED", response.problems().get(0).action());
        assertEquals(2, response.problems().get(0).testCaseCount());
        assertEquals(ids.encode(101L), response.problems().get(0).id());

        ArgumentCaptor<Problem> problemCaptor = ArgumentCaptor.forClass(Problem.class);
        verify(problemRepository).save(problemCaptor.capture());
        Problem savedProblem = problemCaptor.getValue();
        assertEquals(2, savedProblem.getGroups().size());
        assertEquals(CheckerMode.WHITESPACE, savedProblem.getCheckerMode());

        ArgumentCaptor<List<TestCase>> tcCaptor = ArgumentCaptor.forClass(List.class);
        verify(testCaseRepository).saveAll(tcCaptor.capture());
        List<TestCase> savedCases = tcCaptor.getValue();
        assertEquals(2, savedCases.size());
        assertEquals("1 2\n", savedCases.get(0).getInputData());
        assertFalse(savedCases.get(0).isHidden());
        assertEquals(1.0, savedCases.get(0).getScoreWeight());
        assertEquals("10 20\n", savedCases.get(1).getInputData());
        assertTrue(savedCases.get(1).isHidden());
        assertEquals(3.0, savedCases.get(1).getScoreWeight());
    }

    @Test
    void rejectsWholeBatchWhenAnySlugConflictsAndOverwriteIsFalse() throws IOException {
        Map<String, String> entries = new LinkedHashMap<>();
        entries.put("new-one/meta.json", "{\"title\":\"New One\",\"slug\":\"new-one\"}");
        entries.put("existing-one/meta.json", "{\"title\":\"Existing\",\"slug\":\"existing-one\"}");

        Problem existing = new Problem();
        existing.setId(5L);
        existing.setSlug("existing-one");

        when(problemRepository.findBySlug("existing-one")).thenReturn(Optional.of(existing));
        when(problemRepository.findBySlug("new-one")).thenReturn(Optional.empty());
        when(problemRepository.existsByTitle("New One")).thenReturn(false);

        assertThrows(ConflictException.class,
                () -> importService.importZip(zipFile("pack.zip", entries), false));

        verify(problemRepository, never()).save(any());
        verify(testCaseRepository, never()).saveAll(anyList());
    }

    @Test
    void overwritesExistingProblemWhenNoSubmissionsExistAndRejectsWhenSubmissionsExist() throws IOException {
        Map<String, String> entries = new LinkedHashMap<>();
        entries.put("existing/meta.json", "{\"title\":\"Updated Title\",\"slug\":\"existing\",\"published\":true}");
        entries.put("existing/content.md", "Updated content");
        entries.put("existing/testcases/01.in", "7");
        entries.put("existing/testcases/01.out", "14");

        Problem existing = new Problem();
        existing.setId(5L);
        existing.setSlug("existing");
        existing.setTitle("Old Title");
        TestCase oldTc = new TestCase();
        oldTc.setId(99L);
        existing.getTestCases().add(oldTc);

        when(problemRepository.findBySlug("existing")).thenReturn(Optional.of(existing));
        when(submissionRepository.existsByProblemId(5L)).thenReturn(true);

        assertThrows(ConflictException.class,
                () -> importService.importZip(zipFile("pack.zip", entries), true));
        verify(problemRepository, never()).saveAndFlush(any());

        when(submissionRepository.existsByProblemId(5L)).thenReturn(false);
        when(problemRepository.existsByTitleAndIdNot("Updated Title", 5L)).thenReturn(false);
        when(problemRepository.saveAndFlush(existing)).thenReturn(existing);
        when(testCaseRepository.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));

        ProblemImportResponse res = importService.importZip(zipFile("pack.zip", entries), true);
        assertEquals(0, res.createdCount());
        assertEquals(1, res.updatedCount());
        assertEquals("UPDATED", res.problems().get(0).action());
        assertEquals("Updated Title", existing.getTitle());
        assertEquals("Updated content", existing.getContent());
        assertEquals(1, res.problems().get(0).testCaseCount());
    }

    @Test
    void throwsNotFoundWhenGroupNameDoesNotExist() throws IOException {
        Map<String, String> entries = new LinkedHashMap<>();
        entries.put("p1/meta.json", "{\"title\":\"P1\",\"groupNames\":[\"Unknown\"]}");

        when(problemRepository.findBySlug("p1")).thenReturn(Optional.empty());
        when(problemRepository.existsByTitle("P1")).thenReturn(false);
        when(groupRepository.findByName("Unknown")).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class,
                () -> importService.importZip(zipFile("pack.zip", entries), false));
        verify(problemRepository, never()).save(any());
    }

    private static MockMultipartFile zipFile(String name, Map<String, String> entries) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(baos, StandardCharsets.UTF_8)) {
            for (Map.Entry<String, String> e : entries.entrySet()) {
                ZipEntry ze = new ZipEntry(e.getKey());
                zos.putNextEntry(ze);
                zos.write(e.getValue().getBytes(StandardCharsets.UTF_8));
                zos.closeEntry();
            }
        }
        return new MockMultipartFile("file", name, "application/zip", baos.toByteArray());
    }
}
