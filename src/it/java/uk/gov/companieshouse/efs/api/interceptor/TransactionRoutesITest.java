package uk.gov.companieshouse.efs.api.interceptor;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import uk.gov.companieshouse.api.model.efs.submissions.PresenterApi;
import uk.gov.companieshouse.api.model.efs.submissions.SubmissionApi;
import uk.gov.companieshouse.api.model.efs.submissions.SubmissionStatus;
import uk.gov.companieshouse.api.model.transaction.Transaction;
import uk.gov.companieshouse.efs.api.EfsApiApplication;
import uk.gov.companieshouse.efs.api.email.EmailService;
import uk.gov.companieshouse.efs.api.formtemplates.service.FormTemplateService;
import uk.gov.companieshouse.efs.api.payment.PaymentClose;
import uk.gov.companieshouse.efs.api.payment.controller.PaymentController;
import uk.gov.companieshouse.efs.api.payment.service.PaymentTemplateService;
import uk.gov.companieshouse.efs.api.sdk.ApiClientProvider;
import uk.gov.companieshouse.efs.api.submissions.controller.NewSubmissionController;
import uk.gov.companieshouse.efs.api.submissions.mapper.SubmissionApiMapper;
import uk.gov.companieshouse.efs.api.submissions.service.SubmissionService;
import uk.gov.companieshouse.efs.api.transactions.service.TransactionRetrievalException;
import uk.gov.companieshouse.efs.api.transactions.service.TransactionService;
import uk.gov.companieshouse.logging.Logger;
import uk.gov.companieshouse.sdk.manager.ApiSdkManager;

@SpringJUnitWebConfig(TransactionRoutesITest.MvcConfig.class)
@MockitoBean(types = {Clock.class, EmailService.class, FormTemplateService.class, Logger.class,
        PaymentTemplateService.class, SubmissionApiMapper.class})
class TransactionRoutesITest {
    private static final String ID = "transaction-123";
    private static final String FILINGS = "/transactions/" + ID + "/document-upload-filings";
    private static final String SUBMISSION = "submission-123";
    private static final String PASSTHROUGH = "{\"access_token\":\"test-caller\"}";

    @MockitoBean
    private TransactionService transactions;
    @MockitoBean
    private SubmissionService submissions;
    private MockMvc mvc;

    @Configuration
    @EnableWebMvc
    @Import({NewSubmissionController.class, PaymentController.class, AuthenticationHelperImpl.class,
            UserAuthenticationInterceptor.class, LoggingInterceptor.class, TransactionInterceptor.class,
            ApiClientProvider.class})
    static class MvcConfig {
        @Bean
        WebMvcConfigurer application(final UserAuthenticationInterceptor auth, final LoggingInterceptor logging,
                final TransactionInterceptor interceptor) {
            return new EfsApiApplication(auth, logging, interceptor);
        }
    }

    @BeforeEach
    void setUp(final WebApplicationContext context) {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @Test
    void retrievesTransactionBeforeCreatingSubmission() throws Exception {
        when(transactions.getTransaction(ID)).thenReturn(new Transaction());

        mvc.perform(authenticated(createSubmission())).andExpect(status().isCreated());

        var order = inOrder(transactions, submissions);
        order.verify(transactions).getTransaction(ID);
        order.verify(submissions).createSubmission(any(PresenterApi.class));
    }

    @Test
    void missingTransactionStopsCreation() throws Exception {
        when(transactions.getTransaction(ID)).thenThrow(TransactionRetrievalException.downstream(404, null));

        mvc.perform(authenticated(createSubmission())).andExpect(status().isNotFound());

        verifyNoInteractions(submissions);
    }

    @Test
    void unauthenticatedRequestStopsBeforeLookup() throws Exception {
        mvc.perform(createSubmission().header(ApiSdkManager.getEricPassthroughTokenHeader(), PASSTHROUGH))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(transactions, submissions);
    }

    @Test
    void paymentCallbackUpdatesSubmissionAfterLookup() throws Exception {
        when(transactions.getTransaction(ID)).thenReturn(new Transaction());
        var submission = new SubmissionApi();
        submission.setStatus(SubmissionStatus.OPEN);
        when(submissions.readSubmission(SUBMISSION)).thenReturn(submission);

        mvc.perform(authenticated(patch(FILINGS + "/{submissionId}/payment", SUBMISSION))
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"paid\"}"))
                .andExpect(status().isNoContent());

        var order = inOrder(transactions, submissions);
        order.verify(transactions).getTransaction(ID);
        order.verify(submissions).updateSubmissionWithPaymentOutcome(eq(SUBMISSION), any(PaymentClose.class));
    }

    private static MockHttpServletRequestBuilder createSubmission() {
        return post(FILINGS).contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"test@example.org\"}");
    }

    private static MockHttpServletRequestBuilder authenticated(final MockHttpServletRequestBuilder request) {
        return request.header("ERIC-Identity-Type", "key").header("ERIC-Identity", "test-service")
                .header(ApiSdkManager.getEricPassthroughTokenHeader(), PASSTHROUGH);
    }
}
