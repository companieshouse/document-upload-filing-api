package uk.gov.companieshouse.efs.api.submissions.controller;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.handler;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import uk.gov.companieshouse.api.model.efs.submissions.SubmissionApi;
import uk.gov.companieshouse.api.model.efs.submissions.SubmissionStatus;
import uk.gov.companieshouse.efs.api.email.EmailService;
import uk.gov.companieshouse.efs.api.events.service.S3FileDeleteService;
import uk.gov.companieshouse.efs.api.formtemplates.service.FormTemplateService;
import uk.gov.companieshouse.efs.api.interceptor.TransactionFilingInterceptor;
import uk.gov.companieshouse.efs.api.payment.controller.PaymentController;
import uk.gov.companieshouse.efs.api.payment.service.PaymentTemplateService;
import uk.gov.companieshouse.efs.api.submissions.mapper.SubmissionApiMapper;
import uk.gov.companieshouse.efs.api.submissions.model.Submission;
import uk.gov.companieshouse.efs.api.submissions.repository.SubmissionRepository;
import uk.gov.companieshouse.efs.api.submissions.service.SubmissionService;
import uk.gov.companieshouse.logging.Logger;

class TransactionFilingRoutesTest {

    private static final String TRANSACTION_ID = "transaction-123";
    private static final String SUBMISSION_ID = "submission-123";
    private static final String ROOT = "/transactions/{transactionId}/document-upload-filings/{submissionId}";
    private SubmissionService service;
    private SubmissionRepository repository;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        service = mock(SubmissionService.class);
        repository = mock(SubmissionRepository.class);
        var formTemplateService = mock(FormTemplateService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(
                new FetchSubmissionController(service),
                new CompleteSubmissionController(service),
                new CompanyController(service),
                new ConfirmFormTypeController(service, mock(S3FileDeleteService.class)),
                new FileController(service, formTemplateService),
                new ConfirmAuthorisedController(service),
                new PendStatusController(service),
                new PaymentController(service, formTemplateService, mock(PaymentTemplateService.class),
                    mock(EmailService.class), mock(SubmissionApiMapper.class), Clock.systemUTC(), mock(Logger.class)))
            .addInterceptors(new TransactionFilingInterceptor(repository))
            .build();
    }

    static Stream<Arguments> filingRoutes() {
        return Stream.of(
            Arguments.of(HttpMethod.GET, "", FetchSubmissionController.class),
            Arguments.of(HttpMethod.PUT, "", CompleteSubmissionController.class),
            Arguments.of(HttpMethod.PUT, "/company", CompanyController.class),
            Arguments.of(HttpMethod.PUT, "/form", ConfirmFormTypeController.class),
            Arguments.of(HttpMethod.PUT, "/files", FileController.class),
            Arguments.of(HttpMethod.PUT, "/confirmAuthorised", ConfirmAuthorisedController.class),
            Arguments.of(HttpMethod.PUT, "/pend", PendStatusController.class),
            Arguments.of(HttpMethod.GET, "/payment", PaymentController.class),
            Arguments.of(HttpMethod.PATCH, "/payment", PaymentController.class),
            Arguments.of(HttpMethod.PUT, "/payment-sessions", PaymentController.class));
    }

    @ParameterizedTest
    @MethodSource("filingRoutes")
    void rejectsAnotherTransactionsFilingBeforeControllerRuns(HttpMethod method, String suffix, Class<?> controller)
        throws Exception {
        when(repository.read(SUBMISSION_ID)).thenReturn(
            Submission.builder().withId(SUBMISSION_ID).withTransactionId("another-transaction").build());

        mockMvc.perform(request(method, ROOT + suffix, TRANSACTION_ID, SUBMISSION_ID)
                .contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andExpect(handler().handlerType(controller))
            .andExpect(status().isNotFound());

        verifyNoInteractions(service);
    }

    @ParameterizedTest
    @MethodSource("filingRoutes")
    void routesRequestsForTheOwningTransaction(HttpMethod method, String suffix, Class<?> controller)
        throws Exception {
        when(repository.read(SUBMISSION_ID)).thenReturn(
            Submission.builder().withId(SUBMISSION_ID).withTransactionId(TRANSACTION_ID).build());
        if (usesSubmissionRead(method, suffix)) {
            var submission = new SubmissionApi();
            submission.setStatus(SubmissionStatus.OPEN);
            when(service.readSubmission(SUBMISSION_ID)).thenReturn(submission);
        }

        var result = mockMvc.perform(request(method, ROOT + suffix, TRANSACTION_ID, SUBMISSION_ID)
                .contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andExpect(handler().handlerType(controller))
            .andReturn();

        assertNotEquals(404, result.getResponse().getStatus());
    }

    private boolean usesSubmissionRead(HttpMethod method, String suffix) {
        return (method == HttpMethod.GET && (suffix.isEmpty() || suffix.equals("/payment")))
            || (method == HttpMethod.PUT
                && (suffix.equals("/form") || suffix.equals("/files") || suffix.equals("/pend")))
            || (method == HttpMethod.PATCH && suffix.equals("/payment"));
    }

    @Test
    void rejectsMissingAndUnownedSubmissions() throws Exception {
        when(repository.read(SUBMISSION_ID)).thenReturn(null,
            Submission.builder().withId(SUBMISSION_ID).build());

        for (int attempt = 0; attempt < 2; attempt++) {
            mockMvc.perform(request(HttpMethod.GET, ROOT, TRANSACTION_ID, SUBMISSION_ID))
                .andExpect(status().isNotFound());
        }
        verifyNoInteractions(service);
    }

    @Test
    void copiedSubmissionRetainsItsTransaction() {
        var submission = Submission.builder().withTransactionId(TRANSACTION_ID).build();
        org.junit.jupiter.api.Assertions.assertEquals(TRANSACTION_ID,
            Submission.builder(submission).build().getTransactionId());
    }
}
