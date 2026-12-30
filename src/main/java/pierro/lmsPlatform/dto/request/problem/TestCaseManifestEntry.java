package pierro.lmsPlatform.dto.request.problem;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Một phần tử trong testcases/manifest.json.
 * Có thể khai báo theo "name" (tự map <name>.in / <name>.out) hoặc chỉ rõ "input" / "output".
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record TestCaseManifestEntry(
        String name,
        String input,
        String output,
        Boolean hidden,
        Double scoreWeight
) {
}
