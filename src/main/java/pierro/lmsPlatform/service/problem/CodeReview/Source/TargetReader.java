package pierro.lmsPlatform.service.problem.CodeReview.Source;

import java.lang.foreign.Linker.Option;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import lombok.RequiredArgsConstructor;
import pierro.lmsPlatform.dto.request.Judge.SubmitDto;
import pierro.lmsPlatform.entity.problem.Problem;
import pierro.lmsPlatform.entity.problem.Submission;
import pierro.lmsPlatform.repository.problem.ProblemRepository;
import pierro.lmsPlatform.repository.problem.SubmissionRepository;
import pierro.lmsPlatform.repository.project.ProjectSubmissionRepository;
import pierro.lmsPlatform.security.crypto.IdObfuscator;

@Service
@RequiredArgsConstructor
public class TargetReader {

    public record ProblemInfo(String language, String sourceCode, String title, String statement) {}
    public record ProjectInfo(String githubUrl, String title, String description) {}

    private final IdObfuscator idObfuscator;
    private final SubmissionRepository submissions;
    private final ProblemRepository problemRepository;
    private final ProjectSubmissionRepository projectSubmissionRepository;
    private final ProjectSubmissionRepository projectSubmissions;

    @Transactional(readOnly = true)
    public ProblemInfo problem(SubmitDto submitDto) {

        String idProblem = submitDto.idProblem();
        Optional<Problem> p = problemRepository.findById(idObfuscator.decode(idProblem));
        String title = p.get().getTitle();
        String content = p.get().getContent();
        return new ProblemInfo(submitDto.language(), submitDto.sourceCode(),title,content);
    }
}