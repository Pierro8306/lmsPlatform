package pierro.lmsPlatform.service.judge;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import pierro.lmsPlatform.dto.request.Judge.JudgeRequest;
import pierro.lmsPlatform.dto.request.Judge.JudgeRequest.TestCaseData;
import pierro.lmsPlatform.dto.request.Judge.SubmitDto;
import pierro.lmsPlatform.dto.request.problem.ProblemRequest;
import pierro.lmsPlatform.dto.response.Judge.JudgeReport;
import pierro.lmsPlatform.dto.response.problem.ProblemResponse;
import pierro.lmsPlatform.dto.response.problem.StudentProblemDetail;
import pierro.lmsPlatform.entity.auth.Role;
import pierro.lmsPlatform.entity.auth.User;
import pierro.lmsPlatform.entity.problem.CheckerMode;
import pierro.lmsPlatform.entity.problem.Problem;
import pierro.lmsPlatform.entity.problem.TestCase;
import pierro.lmsPlatform.entity.problem.Verdict;
import pierro.lmsPlatform.repository.auth.UserGroupRepository;
import pierro.lmsPlatform.repository.auth.UserRepository;
import pierro.lmsPlatform.repository.problem.ProblemRepository;
import pierro.lmsPlatform.repository.problem.SubmissionRepository;
import pierro.lmsPlatform.repository.problem.TestCaseRepository;
import pierro.lmsPlatform.security.crypto.IdObfuscator;
import pierro.lmsPlatform.security.exception.BadRequestException;
import pierro.lmsPlatform.service.judge.DockerSandbox.CompileResult;
import pierro.lmsPlatform.service.judge.DockerSandbox.RunResult;
import pierro.lmsPlatform.service.judge.DockerSandbox.RunStatus;
import pierro.lmsPlatform.service.problem.AdminProblemService;
import pierro.lmsPlatform.service.problem.StudentProblemService;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ProblemCheckerModeTest {

    @Mock private DockerSandbox sandbox;
    @Mock private ProblemRepository problemRepository;
    @Mock private TestCaseRepository testCaseRepository;
    @Mock private UserGroupRepository userGroupRepository;
    @Mock private SubmissionRepository submissionRepository;
    @Mock private UserRepository userRepository;

    private IdObfuscator ids;
    private JudgeService judgeService;
    private AdminProblemService adminProblemService;
    private StudentProblemService studentProblemService;

    @BeforeEach
    void setUp() {
        ids = new IdObfuscator("test-salt-checker");
        judgeService = new JudgeService(sandbox, new OutputChecker());
        adminProblemService = new AdminProblemService(
                problemRepository, testCaseRepository, userGroupRepository, submissionRepository, ids);
        studentProblemService = new StudentProblemService(
                problemRepository, userRepository, submissionRepository, ids);
    }

    @Test
    void judgeServiceValidatesModeAndEpsilon() {
        List<TestCaseData> tcs = List.of(new TestCaseData(1L, "", "1", 1.0, false));

        JudgeReport neg = judgeService.judge(new JudgeRequest(
                "print(1)", "python", 1000, 65536, tcs, false, CheckerMode.TOKEN, -1e-6));
        assertEquals(Verdict.SE, neg.verdict());

        JudgeReport nan = judgeService.judge(new JudgeRequest(
                "print(1)", "python", 1000, 65536, tcs, false, CheckerMode.TOKEN, Double.NaN));
        assertEquals(Verdict.SE, nan.verdict());

        JudgeReport inf = judgeService.judge(new JudgeRequest(
                "print(1)", "python", 1000, 65536, tcs, false, CheckerMode.TOKEN, Double.POSITIVE_INFINITY));
        assertEquals(Verdict.SE, inf.verdict());

        JudgeReport strictWithEps = judgeService.judge(new JudgeRequest(
                "print(1)", "python", 1000, 65536, tcs, false, CheckerMode.STRICT, 1e-6));
        assertEquals(Verdict.SE, strictWithEps.verdict());

        JudgeReport wsWithEps = judgeService.judge(new JudgeRequest(
                "print(1)", "python", 1000, 65536, tcs, false, CheckerMode.WHITESPACE, 1e-6));
        assertEquals(Verdict.SE, wsWithEps.verdict());
    }

    @Test
    void judgeServiceRunsTokenZeroAndStrictAndFormatsWaMessages() {
        when(sandbox.compile(any(), any())).thenReturn(new CompileResult(true, null, ""));

        // TOKEN với epsilon = 0 bỏ qua khác biệt khoảng trắng
        when(sandbox.run(any(), any(), any(), anyInt(), anyInt()))
                .thenReturn(new RunResult(RunStatus.OK, "1   2\n\n3\n", "", 0, 10, 1000));
        JudgeReport tokenOk = judgeService.judge(new JudgeRequest(
                "print()", "python", 1000, 65536,
                List.of(new TestCaseData(1L, "", "1 2 3", 1.0, false)),
                false, CheckerMode.TOKEN, 0.0));
        assertEquals(Verdict.AC, tokenOk.verdict());

        // STRICT báo WA khi thừa newline cuối và không cắt mất khoảng trắng/newline trong message
        when(sandbox.run(any(), any(), any(), anyInt(), anyInt()))
                .thenReturn(new RunResult(RunStatus.OK, "hi\n", "", 0, 10, 1000));
        JudgeReport strictWa = judgeService.judge(new JudgeRequest(
                "print()", "python", 1000, 65536,
                List.of(new TestCaseData(2L, "", "hi", 1.0, false)),
                false, CheckerMode.STRICT, 0.0));
        assertEquals(Verdict.WA, strictWa.verdict());
        assertEquals("Expected: \"hi\" | Got: \"hi\\n\"", strictWa.results().get(0).message());

        // WHITESPACE giữ khoảng trắng đầu dòng trong thông báo WA
        when(sandbox.run(any(), any(), any(), anyInt(), anyInt()))
                .thenReturn(new RunResult(RunStatus.OK, "hi\n", "", 0, 10, 1000));
        JudgeReport wsWa = judgeService.judge(new JudgeRequest(
                "print()", "python", 1000, 65536,
                List.of(new TestCaseData(3L, "", "  hi", 1.0, false)),
                false, CheckerMode.WHITESPACE, 0.0));
        assertEquals(Verdict.WA, wsWa.verdict());
        assertEquals("Expected:   hi | Got: hi", wsWa.results().get(0).message());
    }

    @Test
    void judgeRequestLegacyConstructorResolvesModeFromEpsilon() {
        List<TestCaseData> tcs = List.of(new TestCaseData(1L, "", "1", 1.0, false));
        JudgeRequest r0 = new JudgeRequest("c", "python", 1000, 65536, tcs, false, 0.0);
        JudgeRequest rEps = new JudgeRequest("c", "python", 1000, 65536, tcs, false, 1e-6);

        assertEquals(CheckerMode.WHITESPACE, r0.checkerMode());
        assertEquals(CheckerMode.TOKEN, rEps.checkerMode());
    }

    @Test
    void adminProblemServiceValidatesAndDefaultsCheckerMode() {
        when(problemRepository.existsBySlug(anyString())).thenReturn(false);
        when(problemRepository.save(any(Problem.class))).thenAnswer(inv -> {
            Problem p = inv.getArgument(0);
            p.setId(42L);
            return p;
        });

        // Omitted -> WHITESPACE / 0.0
        ProblemResponse resDefault = adminProblemService.createProblem(new ProblemRequest(
                "Title", "slug-1", "content", "EASY", 1000, 65536, true,
                null, null, false, null, null, null, null, null));
        assertEquals(CheckerMode.WHITESPACE, resDefault.checkerMode());
        assertEquals(0.0, resDefault.epsilon());

        // Only epsilon > 0 -> inferred TOKEN
        ProblemResponse resInferred = adminProblemService.createProblem(new ProblemRequest(
                "Title", "slug-2", "content", "EASY", 1000, 65536, true,
                null, null, false, null, null, null, null, 1e-6));
        assertEquals(CheckerMode.TOKEN, resInferred.checkerMode());
        assertEquals(1e-6, resInferred.epsilon());

        // TOKEN with -0.0 -> normalized to 0.0
        ProblemResponse resTokenZero = adminProblemService.createProblem(new ProblemRequest(
                "Title", "slug-3", "content", "EASY", 1000, 65536, true,
                null, null, false, null, null, null, CheckerMode.TOKEN, -0.0));
        assertEquals(CheckerMode.TOKEN, resTokenZero.checkerMode());
        assertEquals(Double.doubleToRawLongBits(0.0), Double.doubleToRawLongBits(resTokenZero.epsilon()));

        // STRICT with epsilon > 0 -> BadRequestException
        assertThrows(BadRequestException.class, () -> adminProblemService.createProblem(new ProblemRequest(
                "Title", "slug-4", "content", "EASY", 1000, 65536, true,
                null, null, false, null, null, null, CheckerMode.STRICT, 1e-6)));

        // Infinity epsilon -> BadRequestException
        assertThrows(BadRequestException.class, () -> adminProblemService.createProblem(new ProblemRequest(
                "Title", "slug-5", "content", "EASY", 1000, 65536, true,
                null, null, false, null, null, null, CheckerMode.TOKEN, Double.POSITIVE_INFINITY)));
    }

    @Test
    void studentProblemServicePassesCheckerModeAndEpsilonAndExposesInDetail() {
        Problem p = new Problem();
        p.setId(7L);
        p.setTitle("Float sum");
        p.setPublished(true);
        p.setTimeLimitMs(1000);
        p.setMemoryLimitKb(65536);
        p.setCheckerMode(CheckerMode.TOKEN);
        p.setEpsilon(1e-5);

        TestCase tc = new TestCase();
        tc.setId(10L);
        tc.setInputData("1 2");
        tc.setExpectedOutput("3.0");
        tc.setHidden(false);
        tc.setScoreWeight(1.0);
        p.getTestCases().add(tc);

        JudgeRequest req = studentProblemService.createJudgeRequest(
                p, new SubmitDto("print(3.0)", "python", ids.encode(7L)));
        assertEquals(CheckerMode.TOKEN, req.checkerMode());
        assertEquals(1e-5, req.epsilon());

        Role studentRole = new Role();
        studentRole.setName("STUDENT");
        User u = new User();
        u.setId(1L);
        u.setRole(studentRole);

        when(userRepository.findById(1L)).thenReturn(Optional.of(u));
        when(problemRepository.findById(7L)).thenReturn(Optional.of(p));
        when(submissionRepository.countByProblemIdAndUserId(7L, 1L)).thenReturn(0L);

        StudentProblemDetail detail = studentProblemService.detail(1L, ids.encode(7L));
        assertEquals(CheckerMode.TOKEN, detail.checkerMode());
        assertEquals(1e-5, detail.epsilon());

        // Dữ liệu cũ có checkerMode = null, epsilon = null -> WHITESPACE / 0.0
        p.setCheckerMode(null);
        p.setEpsilon(null);
        JudgeRequest legacyReq = studentProblemService.createJudgeRequest(
                p, new SubmitDto("print(3.0)", "python", ids.encode(7L)));
        assertEquals(CheckerMode.WHITESPACE, legacyReq.checkerMode());
        assertEquals(0.0, legacyReq.epsilon());
    }

    @Test
    void problemRequestDeserializesCheckerModeFromJson() throws Exception {
        com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();

        ProblemRequest omitted = mapper.readValue("""
                {"title":"T","slug":"s","timeLimitMs":1000,"memoryLimitKb":65536,"published":true}
                """, ProblemRequest.class);
        assertNull(omitted.checkerMode());
        assertNull(omitted.epsilon());

        ProblemRequest strict = mapper.readValue("""
                {"title":"T","slug":"s","timeLimitMs":1000,"memoryLimitKb":65536,"published":true,"checkerMode":"STRICT"}
                """, ProblemRequest.class);
        assertEquals(CheckerMode.STRICT, strict.checkerMode());
        assertNull(strict.epsilon());

        ProblemRequest tokenEps = mapper.readValue("""
                {"title":"T","slug":"s","timeLimitMs":1000,"memoryLimitKb":65536,"published":true,"checkerMode":"TOKEN","epsilon":1e-6}
                """, ProblemRequest.class);
        assertEquals(CheckerMode.TOKEN, tokenEps.checkerMode());
        assertEquals(1e-6, tokenEps.epsilon());
    }
}
