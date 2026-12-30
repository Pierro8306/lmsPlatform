package pierro.lmsPlatform.service.problem;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import pierro.lmsPlatform.entity.problem.CheckerMode;
import pierro.lmsPlatform.security.exception.BadRequestException;
import pierro.lmsPlatform.service.problem.ProblemZipParser.ParsedProblem;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class ProblemZipParserTest {

    private final ProblemZipParser parser = new ProblemZipParser();

    @Test
    void parsesMultiProblemPackMatchingExpectedStructure() throws IOException {
        Map<String, String> entries = new LinkedHashMap<>();
        entries.put("dem-so-cach-leo-cau-thang/meta.json", """
                {
                  "title": "Đếm số cách leo cầu thang",
                  "slug": "dem-so-cach-leo-cau-thang",
                  "difficulty": "EASY",
                  "timeLimitMs": 1500,
                  "memoryLimitKb": 131072,
                  "published": true,
                  "startAt": "2026-12-01T08:00:00",
                  "deadline": "2026-12-31T23:59:59",
                  "allowLate": true,
                  "maxAttempts": 5,
                  "groupNames": ["Lop A"],
                  "checkerMode": "token",
                  "epsilon": 1e-6
                }
                """);
        entries.put("dem-so-cach-leo-cau-thang/content.md", "# Leo cầu thang\nCho n bậc.");
        entries.put("dem-so-cach-leo-cau-thang/testcases/01.in", "3\n");
        entries.put("dem-so-cach-leo-cau-thang/testcases/01.out", "3\r\n");
        entries.put("dem-so-cach-leo-cau-thang/testcases/02.in", "5\n");
        entries.put("dem-so-cach-leo-cau-thang/testcases/02.out", "8\n");
        entries.put("dem-so-cach-leo-cau-thang/testcases/03.in", "1\n");
        entries.put("dem-so-cach-leo-cau-thang/testcases/03.out", "1\n");
        entries.put("dem-so-cach-leo-cau-thang/testcases/manifest.json", """
                [
                  { "name": "01", "hidden": false, "scoreWeight": 1.0 },
                  { "input": "02.in", "output": "02.out", "hidden": true, "scoreWeight": 2.5 }
                ]
                """);
        // Ignore OS metadata
        entries.put("__MACOSX/dem-so-cach-leo-cau-thang/._meta.json", "junk");
        entries.put("dem-so-cach-leo-cau-thang/.DS_Store", "junk");

        // Second problem with minimal meta.json, fallback slug from folder name, no manifest.json
        entries.put("bai-tiep-theo/meta.json", """
                {
                  "title": "Bài tiếp theo",
                  "content": "Nội dung fallback"
                }
                """);
        entries.put("bai-tiep-theo/testcases/10.in", "10");
        entries.put("bai-tiep-theo/testcases/10.out", "20");
        entries.put("bai-tiep-theo/testcases/2.in", "2");
        entries.put("bai-tiep-theo/testcases/2.out", "4");

        List<ParsedProblem> result = parser.parse(zipFile("problems-pack.zip", entries));
        assertEquals(2, result.size());

        // Sorted by prefix: bai-tiep-theo comes before dem-so-cach-leo-cau-thang
        ParsedProblem second = result.get(0);
        assertEquals("bai-tiep-theo", second.slug());
        assertEquals("Bài tiếp theo", second.title());
        assertEquals("Nội dung fallback", second.content());
        assertEquals(1000, second.timeLimitMs());
        assertEquals(256 * 1024, second.memoryLimitKb());
        assertFalse(second.published());
        assertEquals(CheckerMode.WHITESPACE, second.checkerMode());
        assertEquals(0.0, second.epsilon());
        assertEquals(2, second.testCases().size());
        // Natural sort: 2 before 10
        assertEquals("2", second.testCases().get(0).inputData());
        assertEquals("4", second.testCases().get(0).expectedOutput());
        assertTrue(second.testCases().get(0).hidden());
        assertEquals(1.0, second.testCases().get(0).scoreWeight());
        assertEquals("10", second.testCases().get(1).inputData());
        assertFalse(second.warnings().isEmpty());

        ParsedProblem first = result.get(1);
        assertEquals("dem-so-cach-leo-cau-thang", first.slug());
        assertEquals("# Leo cầu thang\nCho n bậc.", first.content());
        assertEquals(1500, first.timeLimitMs());
        assertEquals(131072, first.memoryLimitKb());
        assertTrue(first.published());
        assertEquals(LocalDateTime.of(2026, 12, 1, 8, 0, 0), first.startAt());
        assertEquals(LocalDateTime.of(2026, 12, 31, 23, 59, 59), first.deadline());
        assertTrue(first.allowLate());
        assertEquals(5, first.maxAttempts());
        assertEquals(List.of("Lop A"), first.groupNames());
        assertEquals(CheckerMode.TOKEN, first.checkerMode());
        assertEquals(1e-6, first.epsilon());
        assertEquals(2, first.testCases().size());
        assertEquals("3\n", first.testCases().get(0).inputData());
        // Preserves exact CRLF line endings for STRICT mode compatibility
        assertEquals("3\r\n", first.testCases().get(0).expectedOutput());
        assertFalse(first.testCases().get(0).hidden());
        assertEquals(1.0, first.testCases().get(0).scoreWeight());
        assertTrue(first.testCases().get(1).hidden());
        assertEquals(2.5, first.testCases().get(1).scoreWeight());
        // Warns about unused 03.in / 03.out
        assertTrue(first.warnings().stream().anyMatch(w -> w.contains("03.in") && w.contains("03.out")));
    }

    @Test
    void supportsWrapperRootDirectoryAndBomInJsonAndMarkdown() throws IOException {
        Map<String, String> entries = new LinkedHashMap<>();
        entries.put("problems-pack/a-plus-b/meta.json", "\uFEFF{\"title\":\"A + B\",\"checkerMode\":\"STRICT\"}");
        entries.put("problems-pack/a-plus-b/content.md", "\uFEFFTính tổng hai số.");
        entries.put("problems-pack/a-plus-b/testcases/01.in", "");
        entries.put("problems-pack/a-plus-b/testcases/01.out", "  0\n");

        List<ParsedProblem> result = parser.parse(zipFile("pack.zip", entries));
        assertEquals(1, result.size());
        ParsedProblem p = result.get(0);
        assertEquals("a-plus-b", p.slug());
        assertEquals("Tính tổng hai số.", p.content());
        assertEquals(CheckerMode.STRICT, p.checkerMode());
        assertEquals("", p.testCases().get(0).inputData());
        assertEquals("  0\n", p.testCases().get(0).expectedOutput());
    }

    @Test
    void rejectsNonZipPathTraversalNestedAndInvalidProblems() throws IOException {
        // Non-zip content with .zip extension
        MockMultipartFile fakeZip = new MockMultipartFile("file", "bad.zip", "application/zip",
                "not a zip".getBytes(StandardCharsets.UTF_8));
        assertThrows(BadRequestException.class, () -> parser.parse(fakeZip));

        // Path traversal
        MockMultipartFile traversal = zipFile("evil.zip", Map.of("../escape/meta.json", "{\"title\":\"X\"}"));
        assertThrows(BadRequestException.class, () -> parser.parse(traversal));

        // Nested meta.json
        Map<String, String> nested = new LinkedHashMap<>();
        nested.put("a/meta.json", "{\"title\":\"A\",\"slug\":\"a\"}");
        nested.put("a/b/meta.json", "{\"title\":\"B\",\"slug\":\"b\"}");
        assertThrows(BadRequestException.class, () -> parser.parse(zipFile("nested.zip", nested)));

        // Duplicate slug across folders
        Map<String, String> dupSlug = new LinkedHashMap<>();
        dupSlug.put("f1/meta.json", "{\"title\":\"One\",\"slug\":\"same\"}");
        dupSlug.put("f2/meta.json", "{\"title\":\"Two\",\"slug\":\"same\"}");
        assertThrows(BadRequestException.class, () -> parser.parse(zipFile("dup.zip", dupSlug)));

        // Missing paired output when no manifest
        Map<String, String> missingOut = new LinkedHashMap<>();
        missingOut.put("p1/meta.json", "{\"title\":\"P1\"}");
        missingOut.put("p1/testcases/01.in", "1");
        BadRequestException exMissing = assertThrows(BadRequestException.class,
                () -> parser.parse(zipFile("missing-out.zip", missingOut)));
        assertTrue(exMissing.getMessage().contains("01.in"));

        // Invalid epsilon with STRICT mode
        Map<String, String> badChecker = new LinkedHashMap<>();
        badChecker.put("p1/meta.json", "{\"title\":\"P1\",\"checkerMode\":\"STRICT\",\"epsilon\":0.01}");
        assertThrows(BadRequestException.class, () -> parser.parse(zipFile("bad-checker.zip", badChecker)));

        // Deadline before startAt
        Map<String, String> badDates = new LinkedHashMap<>();
        badDates.put("p1/meta.json",
                "{\"title\":\"P1\",\"startAt\":\"2026-12-31T10:00:00\",\"deadline\":\"2026-12-01T10:00:00\"}");
        assertThrows(BadRequestException.class, () -> parser.parse(zipFile("bad-dates.zip", badDates)));

        // Manifest references missing file
        Map<String, String> badManifest = new LinkedHashMap<>();
        badManifest.put("p1/meta.json", "{\"title\":\"P1\"}");
        badManifest.put("p1/testcases/01.in", "1");
        badManifest.put("p1/testcases/manifest.json", "[{\"name\":\"01\",\"hidden\":false,\"scoreWeight\":1}]");
        BadRequestException exManifest = assertThrows(BadRequestException.class,
                () -> parser.parse(zipFile("bad-manifest.zip", badManifest)));
        assertTrue(exManifest.getMessage().contains("01.out"));

        // Non-.zip filename rejected
        MockMultipartFile wrongExt = new MockMultipartFile("file", "pack.rar", "application/octet-stream", new byte[]{1, 2, 3, 4});
        assertThrows(BadRequestException.class, () -> parser.parse(wrongExt));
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
