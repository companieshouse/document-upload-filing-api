package uk.gov.companieshouse.efs.api.interceptor;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import uk.gov.companieshouse.efs.api.submissions.repository.SubmissionRepository;

@Configuration
public class TransactionFilingWebConfiguration implements WebMvcConfigurer {

    private final SubmissionRepository submissionRepository;

    public TransactionFilingWebConfiguration(SubmissionRepository submissionRepository) {
        this.submissionRepository = submissionRepository;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new TransactionFilingInterceptor(submissionRepository))
            .addPathPatterns("/transactions/*/document-upload-filings/*",
                "/transactions/*/document-upload-filings/*/**");
    }
}
