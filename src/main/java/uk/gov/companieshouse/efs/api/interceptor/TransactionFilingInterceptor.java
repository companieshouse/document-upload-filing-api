package uk.gov.companieshouse.efs.api.interceptor;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import org.jspecify.annotations.NonNull;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;
import uk.gov.companieshouse.efs.api.submissions.repository.SubmissionRepository;

public class TransactionFilingInterceptor implements HandlerInterceptor {

    private final SubmissionRepository submissionRepository;

    public TransactionFilingInterceptor(SubmissionRepository submissionRepository) {
        this.submissionRepository = submissionRepository;
    }

    @Override
    public boolean preHandle(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response,
        @NonNull Object handler) {
        Object attribute = request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
        if (attribute instanceof Map<?, ?> variables
            && variables.get("submissionId") instanceof String submissionId
            && variables.get("transactionId") instanceof String transactionId) {
            var submission = submissionRepository.read(submissionId);
            if (submission != null && transactionId.equals(submission.getTransactionId())) {
                return true;
            }
        }
        response.setStatus(HttpServletResponse.SC_NOT_FOUND);
        return false;
    }
}
