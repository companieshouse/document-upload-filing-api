package uk.gov.companieshouse.efs.api.submissions.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import uk.gov.companieshouse.api.model.efs.submissions.SubmissionApi;
import uk.gov.companieshouse.api.model.efs.submissions.SubmissionResponseApi;
import uk.gov.companieshouse.api.model.efs.submissions.SubmissionStatus;
import uk.gov.companieshouse.efs.api.interceptor.TransactionFilingInterceptor;
import uk.gov.companieshouse.efs.api.submissions.model.Submission;
import uk.gov.companieshouse.efs.api.submissions.repository.SubmissionRepository;
import uk.gov.companieshouse.efs.api.submissions.service.SubmissionService;

@SpringJUnitWebConfig(TransactionFilingInterceptorMvcTest.WebConfig.class)
class TransactionFilingInterceptorMvcTest {

    private static final String COLLECTION = "/transactions/transaction-123/document-upload-filings";
    private static final String FILING = COLLECTION + "/submission-123";

    @Autowired
    private WebApplicationContext context;
    @Autowired
    private SubmissionService service;
    @Autowired
    private SubmissionRepository repository;
    private MockMvc mockMvc;

    @Configuration
    @EnableWebMvc
    static class WebConfig implements WebMvcConfigurer {
        @Bean
        SubmissionService submissionService() {
            return mock(SubmissionService.class);
        }

        @Bean
        SubmissionRepository submissionRepository() {
            return mock(SubmissionRepository.class);
        }

        @Bean
        WebMvcConfigurer filingInterceptorConfiguration(SubmissionRepository repository) {
            return new WebMvcConfigurer() {
                @Override
                public void addInterceptors(InterceptorRegistry registry) {
                    registry.addInterceptor(new TransactionFilingInterceptor(repository))
                        .addPathPatterns("/transactions/*/document-upload-filings/*",
                            "/transactions/*/document-upload-filings/*/**");
                }
            };
        }

        @Bean
        NewSubmissionController newSubmissionController(SubmissionService service) {
            return new NewSubmissionController(service);
        }

        @Bean
        FetchSubmissionController fetchSubmissionController(SubmissionService service) {
            return new FetchSubmissionController(service);
        }

        @Bean
        PendStatusController pendStatusController(SubmissionService service) {
            return new PendStatusController(service);
        }
    }

    @BeforeEach
    void setUp() {
        reset(service, repository);
        mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @Test
    void createsFilingWithTransactionIdWithoutCheckingAnExistingFiling() throws Exception {
        when(service.createSubmission(eq("transaction-123"), any()))
            .thenReturn(new SubmissionResponseApi("submission-123"));

        mockMvc.perform(post(COLLECTION).contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"demo@ch.gov.uk\"}"))
            .andExpect(status().isCreated());

        verify(service).createSubmission(eq("transaction-123"), any());
        verifyNoInteractions(repository);
    }

    @Test
    void registeredInterceptorChecksOwnershipOnTheFilingPath() throws Exception {
        when(repository.read("submission-123")).thenReturn(
            Submission.builder().withTransactionId("another-transaction").build(),
            Submission.builder().withTransactionId("transaction-123").build());
        when(service.readSubmission("submission-123")).thenReturn(new SubmissionApi());

        mockMvc.perform(get(FILING)).andExpect(status().isNotFound());
        mockMvc.perform(get(FILING)).andExpect(status().isOk());
    }

    @Test
    void legacySubmissionRoutesAreNotMapped() throws Exception {
        mockMvc.perform(post("/document-upload-filing-api/submissions/new"))
            .andExpect(status().isNotFound());
        mockMvc.perform(get("/document-upload-filing-api/submission/submission-123"))
            .andExpect(status().isNotFound());
        verifyNoInteractions(service, repository);
    }

    @Test
    void registeredInterceptorChecksOwnershipOnSubresourcePaths() throws Exception {
        when(repository.read("submission-123")).thenReturn(
            Submission.builder().withTransactionId("another-transaction").build(),
            Submission.builder().withTransactionId("transaction-123").build());
        var submission = new SubmissionApi();
        submission.setStatus(SubmissionStatus.OPEN);
        when(service.readSubmission("submission-123")).thenReturn(submission);

        mockMvc.perform(put(FILING + "/pend")).andExpect(status().isNotFound());
        mockMvc.perform(put(FILING + "/pend")).andExpect(status().isOk());
    }
}
