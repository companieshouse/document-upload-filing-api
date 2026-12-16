package uk.gov.companieshouse.efs.api;

import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.argThat;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.InOrder;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.servlet.config.annotation.InterceptorRegistration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;

import uk.gov.companieshouse.efs.api.interceptor.LoggingInterceptor;
import uk.gov.companieshouse.efs.api.interceptor.TransactionFilingInterceptor;
import uk.gov.companieshouse.efs.api.interceptor.UserAuthenticationInterceptor;
import uk.gov.companieshouse.efs.api.submissions.repository.SubmissionRepository;

@ExtendWith(MockitoExtension.class)
class EfsApiApplicationTests {
    private EfsApiApplication testApp;

    @Mock
    private UserAuthenticationInterceptor userAuthInterceptor;
    @Mock
    private LoggingInterceptor loggingInterceptor;
    @Mock
    private SubmissionRepository submissionRepository;
    @Mock
    private InterceptorRegistry registry;
    @Mock
    private InterceptorRegistration interceptorRegistration;

    @BeforeEach
    void setUp() {
        testApp = new EfsApiApplication(userAuthInterceptor, loggingInterceptor, submissionRepository);
    }

    @Test
    void addInterceptors() {
        doReturn(interceptorRegistration).when(registry).addInterceptor(userAuthInterceptor);
        doReturn(interceptorRegistration).when(registry).addInterceptor(loggingInterceptor);
        doReturn(interceptorRegistration).when(registry).addInterceptor(
            argThat(TransactionFilingInterceptor.class::isInstance));

        testApp.addInterceptors(registry);

        InOrder inOrder = inOrder(registry);
        inOrder.verify(registry).addInterceptor(userAuthInterceptor);
        inOrder.verify(registry).addInterceptor(argThat(TransactionFilingInterceptor.class::isInstance));
        inOrder.verify(registry).addInterceptor(loggingInterceptor);
        verify(interceptorRegistration).addPathPatterns("/transactions/*/document-upload-filings/*",
            "/transactions/*/document-upload-filings/*/**");
        verify(interceptorRegistration).excludePathPatterns("/healthcheck");
    }

}
