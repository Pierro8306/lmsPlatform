package pierro.lmsPlatform.service.problem;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;
import pierro.lmsPlatform.dto.request.problem.ProblemPackMeta;
import pierro.lmsPlatform.dto.request.problem.TestCaseManifestEntry;
import pierro.lmsPlatform.entity.problem.CheckerMode;
import pierro.lmsPlatform.security.exception.BadRequestException;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.*;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Giải nén và kiểm tra cấu trúc file ZIP chứa một hoặc nhiều bài tập:
 * <pre>
 * problems-pack.zip
 * ├── &lt;slug-bai-1&gt;/
 * │   ├── meta.json
 * │   ├── content.md (tùy chọn)
 * │   └── testcases/
 * │       ├── 01.in
 * │       ├── 01.out
 * │       └── manifest.json (tùy chọn)
 * └── &lt;slug-bai-2&gt;/ ...
 * </pre>
 */
@Component
public class ProblemZipParser {

    public static final long MAX_ZIP_BYTES = 100L * 1024 * 1024;
    public static final long MAX_SINGLE_FILE_BYTES = 10L * 1024 * 1024;
    public static final long MAX_TOTAL_UNCOMPRESSED_BYTES = 200L * 1024 * 1024;
    public static final int MAX_ENTRIES = 5_000;
    public static final int MAX_PROBLEMS_PER_ZIP = 100;
    public static final int MAX_TEST_CASES_PER_PROBLEM = 200;

    static final int DEFAULT_TIME_LIMIT_MS = 1000;
    static final int MIN_TIME_LIMIT_MS = 50;
    static final int MAX_TIME_LIMIT_MS = 30_000;

    static final int DEFAULT_MEMORY_LIMIT_KB = 256 * 1024;
    static final int MIN_MEMORY_LIMIT_KB = 16 * 1024;
    static final int MAX_MEMORY_LIMIT_KB = 2 * 1024 * 1024;

    private static final int MAX_TITLE_LENGTH = 255;
    private static final Pattern SLUG_PATTERN = Pattern.compile("[a-z0-9-]+");
    private static final Pattern DRIVE_PREFIX = Pattern.compile("^[A-Za-z]:");

    private static final ObjectMapper MAPPER = JsonMapper.builder()
            .enable(MapperFeature.ACCEPT_CASE_INSENSITIVE_ENUMS)
            .build();

    public record ParsedTestCase(
            String inputData,
            String expectedOutput,
            boolean hidden,
            double scoreWeight
    ) {
    }

    public record ParsedProblem(
            String folderName,
            String title,
            String slug,
            String content,
            String difficulty,
            int timeLimitMs,
            int memoryLimitKb,
            boolean published,
            LocalDateTime startAt,
            LocalDateTime deadline,
            boolean allowLate,
            Integer maxAttempts,
            List<String> groupIds,
            List<String> groupNames,
            CheckerMode checkerMode,
            double epsilon,
            List<ParsedTestCase> testCases,
            List<String> warnings
    ) {
    }

    public List<ParsedProblem> parse(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BadRequestException("Chưa chọn file ZIP hoặc file rỗng");
        }
        String originalName = Objects.requireNonNullElse(file.getOriginalFilename(), "").trim().toLowerCase(Locale.ROOT);
        if (!originalName.endsWith(".zip")) {
            throw new BadRequestException("Chỉ hỗ trợ file định dạng .zip");
        }
        if (file.getSize() > MAX_ZIP_BYTES) {
            throw new BadRequestException("File ZIP quá lớn (tối đa " + (MAX_ZIP_BYTES / (1024 * 1024)) + "MB)");
        }

        try (InputStream in = file.getInputStream()) {
            return parse(in);
        } catch (BadRequestException e) {
            throw e;
        } catch (IOException e) {
            throw new BadRequestException("Không thể đọc file ZIP");
        }
    }

    public List<ParsedProblem> parse(InputStream inputStream) {
        Map<String, byte[]> files = readZipEntries(inputStream);
        if (files.isEmpty()) {
            throw new BadRequestException("File ZIP rỗng");
        }

        List<String> metaPaths = files.keySet().stream()
                .filter(p -> p.equals("meta.json") || p.endsWith("/meta.json"))
                .sorted()
                .toList();

        if (metaPaths.isEmpty()) {
            throw new BadRequestException("Không tìm thấy file meta.json nào trong file ZIP");
        }
        if (metaPaths.size() > MAX_PROBLEMS_PER_ZIP) {
            throw new BadRequestException("Vượt quá số lượng bài tập tối đa trong một file ZIP (" + MAX_PROBLEMS_PER_ZIP + ")");
        }

        // Chặn cấu trúc lồng meta.json trong thư mục con của một bài tập khác
        List<String> prefixes = metaPaths.stream().map(ProblemZipParser::parentPrefix).toList();
        for (int i = 0; i < prefixes.size(); i++) {
            for (int j = 0; j < prefixes.size(); j++) {
                if (i == j) continue;
                String a = prefixes.get(i);
                String b = prefixes.get(j);
                if (b.startsWith(a)) {
                    throw new BadRequestException("Cấu trúc ZIP không hợp lệ: phát hiện thư mục bài tập lồng nhau ("
                            + displayFolder(b) + " nằm trong " + displayFolder(a) + ")");
                }
            }
        }

        List<ParsedProblem> parsed = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        Map<String, String> seenSlugs = new HashMap<>();
        Map<String, String> seenTitles = new HashMap<>();

        for (String metaPath : metaPaths) {
            String prefix = parentPrefix(metaPath);
            String folderName = lastSegment(prefix);
            String label = displayFolder(prefix);
            try {
                ParsedProblem problem = parseProblem(prefix, folderName, metaPath, files);
                String existingSlugFolder = seenSlugs.putIfAbsent(problem.slug(), label);
                if (existingSlugFolder != null) {
                    errors.add("[" + label + "] Trùng slug '" + problem.slug() + "' với " + existingSlugFolder);
                    continue;
                }
                String titleKey = problem.title().toLowerCase(Locale.ROOT);
                String existingTitleFolder = seenTitles.putIfAbsent(titleKey, label);
                if (existingTitleFolder != null) {
                    errors.add("[" + label + "] Trùng title '" + problem.title() + "' với " + existingTitleFolder);
                    continue;
                }
                parsed.add(problem);
            } catch (BadRequestException e) {
                errors.add("[" + label + "] " + e.getMessage());
            }
        }

        if (!errors.isEmpty()) {
            throw new BadRequestException(String.join("; ", errors));
        }
        return parsed;
    }

    private ParsedProblem parseProblem(String prefix, String folderName, String metaPath, Map<String, byte[]> files) {
        ProblemPackMeta meta = readJson(files.get(metaPath), ProblemPackMeta.class, "meta.json");
        if (meta == null) {
            throw new BadRequestException("meta.json không được rỗng");
        }

        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        String title = meta.title() == null ? "" : meta.title().trim();
        if (title.isEmpty()) {
            errors.add("Thiếu trường 'title' trong meta.json");
        } else if (title.length() > MAX_TITLE_LENGTH) {
            errors.add("Trường 'title' tối đa " + MAX_TITLE_LENGTH + " ký tự");
        }

        String slug = hasText(meta.slug()) ? meta.slug().trim() : folderName;
        if (!hasText(slug)) {
            errors.add("Thiếu trường 'slug' trong meta.json");
        } else if (!SLUG_PATTERN.matcher(slug).matches()) {
            errors.add("Slug '" + slug + "' không hợp lệ (chỉ chấp nhận chữ thường a-z, số 0-9 và dấu '-')");
        }

        int timeLimitMs = meta.timeLimitMs() == null ? DEFAULT_TIME_LIMIT_MS : meta.timeLimitMs();
        if (timeLimitMs < MIN_TIME_LIMIT_MS || timeLimitMs > MAX_TIME_LIMIT_MS) {
            errors.add("timeLimitMs phải từ " + MIN_TIME_LIMIT_MS + " đến " + MAX_TIME_LIMIT_MS);
        }

        int memoryLimitKb = meta.memoryLimitKb() == null ? DEFAULT_MEMORY_LIMIT_KB : meta.memoryLimitKb();
        if (memoryLimitKb < MIN_MEMORY_LIMIT_KB || memoryLimitKb > MAX_MEMORY_LIMIT_KB) {
            errors.add("memoryLimitKb phải từ " + MIN_MEMORY_LIMIT_KB + " đến " + MAX_MEMORY_LIMIT_KB);
        }

        if (meta.maxAttempts() != null && meta.maxAttempts() < 1) {
            errors.add("maxAttempts phải >= 1");
        }

        LocalDateTime startAt = parseDateTime(meta.startAt(), "startAt", errors);
        LocalDateTime deadline = parseDateTime(meta.deadline(), "deadline", errors);
        if (startAt != null && deadline != null && !deadline.isAfter(startAt)) {
            errors.add("deadline phải sau startAt");
        }

        double epsilon = meta.epsilon() == null ? 0.0 : meta.epsilon();
        CheckerMode checkerMode = CheckerMode.WHITESPACE;
        if (!Double.isFinite(epsilon) || epsilon < 0) {
            errors.add("epsilon phải là số hữu hạn >= 0");
        } else {
            if (epsilon == 0.0) epsilon = 0.0;
            checkerMode = CheckerMode.resolve(meta.checkerMode(), epsilon);
            if (checkerMode != CheckerMode.TOKEN && epsilon > 0) {
                errors.add("epsilon > 0 chỉ được dùng với checkerMode = TOKEN");
            }
        }

        String contentPath = prefix + "content.md";
        String content = files.containsKey(contentPath)
                ? stripBom(new String(files.get(contentPath), StandardCharsets.UTF_8))
                : meta.content();

        List<ParsedTestCase> testCases = parseTestCases(prefix + "testcases/", files, errors, warnings);

        if (!errors.isEmpty()) {
            throw new BadRequestException(String.join("; ", errors));
        }

        return new ParsedProblem(
                folderName,
                title,
                slug,
                content,
                meta.difficulty(),
                timeLimitMs,
                memoryLimitKb,
                Boolean.TRUE.equals(meta.published()),
                startAt,
                deadline,
                Boolean.TRUE.equals(meta.allowLate()),
                meta.maxAttempts(),
                meta.groupIds() == null ? List.of() : meta.groupIds(),
                meta.groupNames() == null ? List.of() : meta.groupNames(),
                checkerMode,
                epsilon,
                testCases,
                warnings
        );
    }

    private List<ParsedTestCase> parseTestCases(String tcPrefix,
                                                Map<String, byte[]> files,
                                                List<String> errors,
                                                List<String> warnings) {
        Map<String, byte[]> tcFiles = new HashMap<>();
        for (Map.Entry<String, byte[]> entry : files.entrySet()) {
            String path = entry.getKey();
            if (!path.startsWith(tcPrefix)) continue;
            String rel = path.substring(tcPrefix.length());
            // Chỉ lấy file trực tiếp trong testcases/
            if (rel.isEmpty() || rel.contains("/")) continue;
            tcFiles.put(rel, entry.getValue());
        }

        List<ParsedTestCase> result = new ArrayList<>();
        if (tcFiles.containsKey("manifest.json")) {
            List<TestCaseManifestEntry> entries;
            try {
                entries = readJsonList(tcFiles.get("manifest.json"), new TypeReference<List<TestCaseManifestEntry>>() {}, "testcases/manifest.json");
            } catch (BadRequestException e) {
                errors.add(e.getMessage());
                return List.of();
            }

            if (entries == null) {
                errors.add("testcases/manifest.json không được rỗng");
                return List.of();
            }
            if (entries.size() > MAX_TEST_CASES_PER_PROBLEM) {
                errors.add("Số lượng test case vượt quá giới hạn tối đa (" + MAX_TEST_CASES_PER_PROBLEM + ")");
                return List.of();
            }

            Set<String> usedFiles = new HashSet<>();
            Set<String> seenPairs = new HashSet<>();

            for (int i = 0; i < entries.size(); i++) {
                TestCaseManifestEntry entry = entries.get(i);
                int idx = i + 1;
                if (entry == null) {
                    errors.add("Phần tử #" + idx + " trong manifest.json bị null");
                    continue;
                }

                String inputFile = resolveTestFileName(entry.input(), entry.name(), ".in");
                String outputFile = resolveTestFileName(entry.output(), entry.name(), ".out");
                if (!hasText(inputFile) || !hasText(outputFile)) {
                    errors.add("Phần tử #" + idx + " trong manifest.json thiếu 'name' hoặc 'input'/'output'");
                    continue;
                }
                if (!isSimpleFileName(inputFile) || !isSimpleFileName(outputFile)) {
                    errors.add("Phần tử #" + idx + " trong manifest.json có tên file không hợp lệ: "
                            + inputFile + " / " + outputFile);
                    continue;
                }

                boolean missing = false;
                if (!tcFiles.containsKey(inputFile)) {
                    errors.add("Không tìm thấy file test input: testcases/" + inputFile);
                    missing = true;
                }
                if (!tcFiles.containsKey(outputFile)) {
                    errors.add("Không tìm thấy file test output: testcases/" + outputFile);
                    missing = true;
                }
                if (missing) continue;

                String pairKey = inputFile + "\0" + outputFile;
                if (!seenPairs.add(pairKey)) {
                    errors.add("Trùng cặp test case trong manifest.json: " + inputFile + " / " + outputFile);
                    continue;
                }

                double scoreWeight = entry.scoreWeight() == null ? 1.0 : entry.scoreWeight();
                if (!Double.isFinite(scoreWeight) || scoreWeight < 0) {
                    errors.add("scoreWeight không hợp lệ ở phần tử #" + idx + " trong manifest.json (phải là số >= 0)");
                    continue;
                }
                if (scoreWeight == 0.0) scoreWeight = 0.0;

                boolean hidden = entry.hidden() == null || entry.hidden();
                // Giữ nguyên từng ký tự/whitespace/newline của .in và .out (phục vụ chế độ STRICT)
                String inputData = new String(tcFiles.get(inputFile), StandardCharsets.UTF_8);
                String expectedOutput = new String(tcFiles.get(outputFile), StandardCharsets.UTF_8);

                usedFiles.add(inputFile);
                usedFiles.add(outputFile);
                result.add(new ParsedTestCase(inputData, expectedOutput, hidden, scoreWeight));
            }

            List<String> unused = tcFiles.keySet().stream()
                    .filter(n -> (n.endsWith(".in") || n.endsWith(".out")) && !usedFiles.contains(n))
                    .sorted(NATURAL_ORDER)
                    .toList();
            if (!unused.isEmpty()) {
                warnings.add("Có file test không được khai báo trong manifest.json (đã bỏ qua): " + String.join(", ", unused));
            }
        } else {
            // Không có manifest.json: tự ghép cặp *.in và *.out theo tên, sắp xếp tự nhiên
            Set<String> inBases = new TreeSet<>(NATURAL_ORDER);
            Set<String> outBases = new TreeSet<>(NATURAL_ORDER);
            for (String fileName : tcFiles.keySet()) {
                if (fileName.endsWith(".in") && fileName.length() > 3) {
                    inBases.add(fileName.substring(0, fileName.length() - 3));
                } else if (fileName.endsWith(".out") && fileName.length() > 4) {
                    outBases.add(fileName.substring(0, fileName.length() - 4));
                }
            }

            Set<String> allBases = new TreeSet<>(NATURAL_ORDER);
            allBases.addAll(inBases);
            allBases.addAll(outBases);

            if (allBases.size() > MAX_TEST_CASES_PER_PROBLEM) {
                errors.add("Số lượng test case vượt quá giới hạn tối đa (" + MAX_TEST_CASES_PER_PROBLEM + ")");
                return List.of();
            }

            for (String base : allBases) {
                boolean hasIn = inBases.contains(base);
                boolean hasOut = outBases.contains(base);
                if (!hasIn) {
                    errors.add("Thiếu file input tương ứng cho testcases/" + base + ".out");
                    continue;
                }
                if (!hasOut) {
                    errors.add("Thiếu file output tương ứng cho testcases/" + base + ".in");
                    continue;
                }
                String inputData = new String(tcFiles.get(base + ".in"), StandardCharsets.UTF_8);
                String expectedOutput = new String(tcFiles.get(base + ".out"), StandardCharsets.UTF_8);
                result.add(new ParsedTestCase(inputData, expectedOutput, true, 1.0));
            }

            if (!result.isEmpty()) {
                warnings.add("Không có manifest.json: tự ghép cặp test case với mặc định hidden=true, scoreWeight=1.0");
            }
        }

        if (result.isEmpty() && errors.isEmpty()) {
            warnings.add("Không có test case nào trong thư mục testcases/");
        }

        return result;
    }

    private Map<String, byte[]> readZipEntries(InputStream rawIn) {
        Map<String, byte[]> files = new LinkedHashMap<>();
        long totalBytes = 0;
        int entryCount = 0;

        try (BufferedInputStream bis = new BufferedInputStream(rawIn)) {
            if (!hasZipMagic(bis)) {
                throw new BadRequestException("File tải lên không phải định dạng ZIP hợp lệ");
            }
            try (ZipInputStream zis = new ZipInputStream(bis, StandardCharsets.UTF_8)) {
                ZipEntry entry;
                while ((entry = zis.getNextEntry()) != null) {
                    entryCount++;
                    if (entryCount > MAX_ENTRIES) {
                        throw new BadRequestException("File ZIP chứa quá nhiều mục (tối đa " + MAX_ENTRIES + ")");
                    }

                    String normalized = normalizeEntryPath(entry.getName());
                    if (entry.isDirectory() || normalized.isEmpty() || shouldIgnore(normalized)) {
                        zis.closeEntry();
                        continue;
                    }

                    long remaining = MAX_TOTAL_UNCOMPRESSED_BYTES - totalBytes;
                    long maxForThisFile = Math.min(MAX_SINGLE_FILE_BYTES, remaining);
                    byte[] data = readBounded(zis, maxForThisFile, normalized);
                    totalBytes += data.length;

                    if (files.putIfAbsent(normalized, data) != null) {
                        throw new BadRequestException("File ZIP có đường dẫn bị trùng: " + normalized);
                    }
                    zis.closeEntry();
                }
            }
        } catch (BadRequestException e) {
            throw e;
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("Tên file trong ZIP không hợp lệ (hãy nén với chuẩn UTF-8)");
        } catch (IOException e) {
            throw new BadRequestException("File ZIP bị lỗi hoặc không đúng định dạng");
        }

        return files;
    }

    private static boolean hasZipMagic(BufferedInputStream bis) throws IOException {
        bis.mark(4);
        byte[] magic = bis.readNBytes(4);
        bis.reset();
        if (magic.length < 4) return false;
        return magic[0] == 'P' && magic[1] == 'K'
                && ((magic[2] == 3 && magic[3] == 4)
                || (magic[2] == 5 && magic[3] == 6)
                || (magic[2] == 7 && magic[3] == 8));
    }

    private static byte[] readBounded(InputStream in, long maxBytes, String entryName) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        long total = 0;
        int n;
        while ((n = in.read(buffer)) != -1) {
            total += n;
            if (total > maxBytes) {
                if (maxBytes == MAX_SINGLE_FILE_BYTES) {
                    throw new BadRequestException("File trong ZIP vượt quá dung lượng tối đa ("
                            + (MAX_SINGLE_FILE_BYTES / (1024 * 1024)) + "MB): " + entryName);
                }
                throw new BadRequestException("Tổng dung lượng giải nén vượt quá giới hạn ("
                        + (MAX_TOTAL_UNCOMPRESSED_BYTES / (1024 * 1024)) + "MB)");
            }
            out.write(buffer, 0, n);
        }
        return out.toByteArray();
    }

    private static String normalizeEntryPath(String rawName) {
        if (rawName == null) {
            throw new BadRequestException("Tên mục trong file ZIP bị null");
        }
        if (rawName.indexOf('\0') >= 0) {
            throw new BadRequestException("Đường dẫn trong file ZIP không hợp lệ");
        }
        String p = rawName.replace('\\', '/').trim();
        if (p.startsWith("/") || DRIVE_PREFIX.matcher(p).find()) {
            throw new BadRequestException("Đường dẫn tuyệt đối không được phép trong file ZIP: " + rawName);
        }
        while (p.startsWith("./")) {
            p = p.substring(2);
        }
        while (p.endsWith("/")) {
            p = p.substring(0, p.length() - 1);
        }
        if (p.isEmpty()) return "";

        String[] segments = p.split("/");
        List<String> clean = new ArrayList<>(segments.length);
        for (String seg : segments) {
            if (seg.equals("..")) {
                throw new BadRequestException("Đường dẫn không an toàn trong file ZIP: " + rawName);
            }
            if (seg.isEmpty() || seg.equals(".")) continue;
            clean.add(seg);
        }
        return String.join("/", clean);
    }

    private static boolean shouldIgnore(String path) {
        if (path.startsWith("__MACOSX/") || path.equals("__MACOSX")) return true;
        String name = path.contains("/") ? path.substring(path.lastIndexOf('/') + 1) : path;
        return name.equals(".DS_Store") || name.equalsIgnoreCase("Thumbs.db");
    }

    private static String parentPrefix(String filePath) {
        int slash = filePath.lastIndexOf('/');
        return slash < 0 ? "" : filePath.substring(0, slash + 1);
    }

    private static String lastSegment(String prefix) {
        if (prefix.isEmpty()) return "";
        String trimmed = prefix.endsWith("/") ? prefix.substring(0, prefix.length() - 1) : prefix;
        int slash = trimmed.lastIndexOf('/');
        return slash < 0 ? trimmed : trimmed.substring(slash + 1);
    }

    private static String displayFolder(String prefix) {
        return prefix.isEmpty() ? "<root>" : prefix.substring(0, prefix.length() - 1);
    }

    private static String resolveTestFileName(String explicit, String baseName, String ext) {
        if (hasText(explicit)) return explicit.trim();
        if (hasText(baseName)) return baseName.trim() + ext;
        return null;
    }

    private static boolean isSimpleFileName(String name) {
        return hasText(name)
                && !name.contains("/")
                && !name.contains("\\")
                && !name.contains("..")
                && name.indexOf('\0') < 0;
    }

    private static <T> T readJson(byte[] bytes, Class<T> type, String label) {
        try {
            String json = stripBom(new String(bytes, StandardCharsets.UTF_8)).trim();
            if (json.isEmpty()) return null;
            return MAPPER.readValue(json, type);
        } catch (IOException e) {
            throw new BadRequestException("File " + label + " không đúng định dạng JSON");
        }
    }

    private static <T> T readJsonList(byte[] bytes, TypeReference<T> type, String label) {
        try {
            String json = stripBom(new String(bytes, StandardCharsets.UTF_8)).trim();
            if (json.isEmpty()) return null;
            return MAPPER.readValue(json, type);
        } catch (IOException e) {
            throw new BadRequestException("File " + label + " không đúng định dạng mảng JSON");
        }
    }

    private static LocalDateTime parseDateTime(String raw, String field, List<String> errors) {
        if (!hasText(raw)) return null;
        String normalized = raw.trim().replace(' ', 'T');
        try {
            return LocalDateTime.parse(normalized, DateTimeFormatter.ISO_LOCAL_DATE_TIME);
        } catch (DateTimeParseException e) {
            errors.add("Trường '" + field + "' không đúng định dạng ISO (ví dụ: 2026-12-31T08:00:00)");
            return null;
        }
    }

    private static String stripBom(String s) {
        return s.startsWith("\uFEFF") ? s.substring(1) : s;
    }

    private static boolean hasText(String s) {
        return s != null && !s.isBlank();
    }

    /** Sắp xếp tự nhiên: "01" < "02" < "2" < "10" thay vì "10" < "2". */
    static final Comparator<String> NATURAL_ORDER = (a, b) -> {
        int i = 0, j = 0;
        int lenA = a.length(), lenB = b.length();
        while (i < lenA && j < lenB) {
            char ca = a.charAt(i);
            char cb = b.charAt(j);
            if (Character.isDigit(ca) && Character.isDigit(cb)) {
                int startA = i, startB = j;
                while (i < lenA && Character.isDigit(a.charAt(i))) i++;
                while (j < lenB && Character.isDigit(b.charAt(j))) j++;
                String numA = stripLeadingZeros(a.substring(startA, i));
                String numB = stripLeadingZeros(b.substring(startB, j));
                if (numA.length() != numB.length()) {
                    return Integer.compare(numA.length(), numB.length());
                }
                int cmp = numA.compareTo(numB);
                if (cmp != 0) return cmp;
                int rawLenCmp = Integer.compare(i - startA, j - startB);
                if (rawLenCmp != 0) return rawLenCmp;
            } else {
                if (ca != cb) return Character.compare(ca, cb);
                i++;
                j++;
            }
        }
        return Integer.compare(lenA - i, lenB - j);
    };

    private static String stripLeadingZeros(String digits) {
        int i = 0;
        while (i < digits.length() - 1 && digits.charAt(i) == '0') i++;
        return digits.substring(i);
    }
}
