package uk.gov.companieshouse.efs.api.interceptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import uk.gov.companieshouse.api.model.transaction.Transaction;
import uk.gov.companieshouse.efs.api.EfsApiApplication;
import uk.gov.companieshouse.efs.api.sdk.ApiClientProvider;
import uk.gov.companieshouse.efs.api.transactions.service.TransactionRetrievalException;
import uk.gov.companieshouse.efs.api.transactions.service.TransactionRetrievalException.Reason;
import uk.gov.companieshouse.efs.api.transactions.service.TransactionService;
import uk.gov.companieshouse.logging.Logger;
import uk.gov.companieshouse.sdk.manager.ApiSdkManager;

@SpringJUnitWebConfig(ApiClientProvider.class)
class TransactionInterceptorTest {
    private static final String PASSTHROUGH_HEADER = ApiSdkManager.getEricPassthroughTokenHeader();
    private static final String REQUEST_ID_HEADER = ApiSdkManager.getXRequestIdHeader();
    private static final String TRANSACTION_ID = "037115-202415-091081";
    private static final String PATH = "/transactions/" + TRANSACTION_ID + "/submission";
    private static final String PASSTHROUGH = "passthrough";
    private static final String REQUEST_ID = "request-id";
    private static final String PROCESSED = "processed";

    private final TransactionService service = mock(TransactionService.class);
    private final UserAuthenticationInterceptor auth = mock(UserAuthenticationInterceptor.class);
    private final Logger logger = mock(Logger.class);
    private final ApiClientProvider provider;
    private final TransactionInterceptor interceptor;
    private final Transaction transaction = new Transaction();
    private final TestController controller = new TestController();
    private MockMvc mvc;

    @Autowired
    TransactionInterceptorTest(final ApiClientProvider provider) {
        this.provider = provider;
        this.interceptor = new TransactionInterceptor(service, provider, logger);
    }

    @BeforeEach
    void setUp() {
        var logging = mock(LoggingInterceptor.class);
        when(auth.preHandle(any(), any(), any())).thenReturn(true);
        when(logging.preHandle(any(), any(), any())).thenReturn(true);
        var registry = new TestRegistry();
        new EfsApiApplication(auth, logging, interceptor).addInterceptors(registry);
        mvc = MockMvcBuilders.standaloneSetup(controller).addInterceptors(registry.handlers()).build();
    }

    @ParameterizedTest
    @ValueSource(strings = {PATH, "/transactions/" + TRANSACTION_ID + "/files"})
    void suppliesOriginalTransactionToController(final String path) throws Exception {
        when(service.getTransaction(TRANSACTION_ID)).thenReturn(transaction);

        mvc.perform(get(path).header(PASSTHROUGH_HEADER, PASSTHROUGH).header(REQUEST_ID_HEADER, REQUEST_ID))
            .andExpect(status().isOk())
            .andExpect(content().string(PROCESSED));

        verify(service).getTransaction(TRANSACTION_ID);
        verify(logger).infoContext(REQUEST_ID, "Transaction retrieved successfully",
            Map.of("transaction_id", TRANSACTION_ID));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/healthcheck", "/form-templates", "/category-templates",
        "/company-auth-allow-list", "/private/transactions/id", "/submission/id"})
    void bypassesNonTransactionRoutes(final String path) throws Exception {
        mvc.perform(get(path)).andExpect(status().isOk()).andExpect(content().string(PROCESSED));

        verifyNoInteractions(service, logger);
    }

    @Test
    void authenticationFailureStopsTransactionLookup() throws Exception {
        when(auth.preHandle(any(), any(), any())).thenAnswer(invocation -> {
            invocation.getArgument(1, HttpServletResponse.class).setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            return false;
        });

        mvc.perform(get(PATH).header(PASSTHROUGH_HEADER, PASSTHROUGH))
            .andExpect(status().isUnauthorized());

        verifyNoInteractions(service, logger);
    }

    @Test
    void usesExistingRequestAttributeInPreferenceToHeader() throws Exception {
        when(service.getTransaction(TRANSACTION_ID)).thenReturn(transaction);

        mvc.perform(get(PATH).header(PASSTHROUGH_HEADER, PASSTHROUGH).header(REQUEST_ID_HEADER, "incoming")
                .requestAttr(REQUEST_ID_HEADER, REQUEST_ID))
                .andExpect(status().isOk());

        verify(logger).infoContext(eq(REQUEST_ID), anyString(), eq(Map.of("transaction_id", TRANSACTION_ID)));
    }

    @Test
    void usesHeaderWhenRequestAttributeIsBlank() throws Exception {
        when(service.getTransaction(TRANSACTION_ID)).thenReturn(transaction);

        var result = mvc.perform(get(PATH).header(PASSTHROUGH_HEADER, PASSTHROUGH)
                .header(REQUEST_ID_HEADER, REQUEST_ID).requestAttr(REQUEST_ID_HEADER, " "))
                .andExpect(status().isOk()).andReturn();

        assertEquals(REQUEST_ID, result.getRequest().getAttribute(REQUEST_ID_HEADER));
        verify(logger).infoContext(eq(REQUEST_ID), anyString(), eq(Map.of("transaction_id", TRANSACTION_ID)));
    }

    @Test
    void usesGeneratedRequestIdOnFailure() throws Exception {
        when(service.getTransaction(TRANSACTION_ID)).thenThrow(apiError(503));

        var result = mvc.perform(get(PATH).header(PASSTHROUGH_HEADER, PASSTHROUGH))
                .andExpect(status().isInternalServerError())
                .andReturn();

        assertNull(result.getRequest().getAttribute(TransactionInterceptor.TRANSACTION_ATTRIBUTE));
        String requestId = (String) result.getRequest().getAttribute(REQUEST_ID_HEADER);
        assertFalse(requestId.isBlank());
        verify(logger).errorContext(requestId, "Transactions API returned an error", null, downstreamErrorData(503));
        verifyNoMoreInteractions(logger);
    }

    @ParameterizedTest
    @ValueSource(strings = {"not-json", "null", "{}", "{\"access_token\":\" \"}"})
    void rejectsMalformedPassthroughWithoutLoggingHeader(final String passthrough) throws Exception {
        var realService = new TransactionService(provider);
        when(service.getTransaction(TRANSACTION_ID))
            .thenAnswer(invocation -> realService.getTransaction(TRANSACTION_ID));

        mvc.perform(get(PATH).header(PASSTHROUGH_HEADER, passthrough).header(REQUEST_ID_HEADER, REQUEST_ID))
            .andExpect(status().isUnauthorized()).andExpect(content().string(""));

        verify(logger).infoContext(REQUEST_ID, "Invalid ERIC passthrough header", logData(401));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = " ")
    void omitsInvalidIdWhenPassthroughIsMissing(final String header) throws Exception {
        var request = get("/transactions/invalid@id/submission").header(REQUEST_ID_HEADER, REQUEST_ID);
        if (header != null) {
            request.header(PASSTHROUGH_HEADER, header);
        }
        mvc.perform(request).andExpect(status().isUnauthorized());

        verify(logger).infoContext(eq(REQUEST_ID), anyString(), eq(Map.of("status", 401)));
        verifyNoInteractions(service);
    }

    @Test
    void leavesUnmappedHandlersToSpring() {
        var request = new MockHttpServletRequest();

        assertTrue(interceptor.preHandle(request, new MockHttpServletResponse(), new Object()));
        verifyNoInteractions(service, logger);
    }

    @Test
    void unmappedTransactionRouteIsNotFound() throws Exception {
        mvc.perform(get("/transactions/" + TRANSACTION_ID + "/unknown").header(PASSTHROUGH_HEADER, PASSTHROUGH))
            .andExpect(status().isNotFound());

        verifyNoInteractions(service, logger);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = " ")
    void requiresPassthroughHeader(final String passthrough) throws Exception {
        var request = get(PATH).header(REQUEST_ID_HEADER, REQUEST_ID);
        if (passthrough != null) {
            request.header(PASSTHROUGH_HEADER, passthrough);
        }

        mvc.perform(request).andExpect(status().isUnauthorized()).andExpect(content().string(""));

        verifyNoInteractions(service);
        verify(logger).infoContext(eq(REQUEST_ID), anyString(), eq(Map.of("status", 401,
            "transaction_id", TRANSACTION_ID)));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "a/b", ".", "..", "a?b", "a#b", "a b"})
    void rejectsInvalidTransactionIdBeforeLookup(final String transactionId,
        @Autowired final MockHttpServletRequest request) throws Exception {
        request.addHeader(PASSTHROUGH_HEADER, PASSTHROUGH);
        if (transactionId != null) {
            request.setAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE,
                Map.of("transaction_id", transactionId));
        }
        var response = new MockHttpServletResponse();

        assertFalse(interceptor.preHandle(request, response, handlerMethod()));
        assertEquals(400, response.getStatus());
        assertNull(request.getAttribute(TransactionInterceptor.TRANSACTION_ATTRIBUTE));
        verify(logger).infoContext(anyString(), anyString(), eq(Map.of("status", 400)));
        verifyNoInteractions(service);
    }

    @ParameterizedTest
    @CsvSource({"400,400", "401,401", "403,403", "404,404"})
    void preservesDownstreamClientErrors(final int downstream, final int expected) throws Exception {
        when(service.getTransaction(TRANSACTION_ID)).thenThrow(apiError(downstream));

        performRejected(expected);

        verify(logger).infoContext(REQUEST_ID, "Transactions API returned an error",
            Map.of("status", expected, "transaction_id", TRANSACTION_ID, "downstream_status", downstream));
    }

    @ParameterizedTest
    @ValueSource(ints = {429, 500, 502, 503})
    void mapsOtherDownstreamErrorsTo500(final int downstream) throws Exception {
        when(service.getTransaction(TRANSACTION_ID)).thenThrow(apiError(downstream));

        performRejected(500);

        verify(logger).errorContext(REQUEST_ID, "Transactions API returned an error", null,
            downstreamErrorData(downstream));
        verifyNoMoreInteractions(logger);
    }

    @Test
    void rejectsEmptyTransaction() throws Exception {
        when(service.getTransaction(TRANSACTION_ID)).thenThrow(TransactionRetrievalException.of(Reason.EMPTY, null));

        performRejected(500);

        verify(logger).errorContext(REQUEST_ID, "Empty transaction response", null, logData(500));
    }

    @Test
    void mapsSdkUriFailureTo400() throws Exception {
        when(service.getTransaction(TRANSACTION_ID))
            .thenThrow(TransactionRetrievalException.of(Reason.INVALID_URI, null));

        performRejected(400);

        verify(logger).infoContext(eq(REQUEST_ID), anyString(), eq(logData(400)));
    }

    @Test
    void mapsLookupFailureTo500AndLogsOnlyTheCauseType() throws Exception {
        var cause = new IOException("Private connection detail");
        when(service.getTransaction(TRANSACTION_ID)).thenThrow(TransactionRetrievalException.of(Reason.LOOKUP, cause));

        performRejected(500);

        verify(logger).errorContext(REQUEST_ID, "Transaction lookup failed", null,
            Map.of("status", 500, "transaction_id", TRANSACTION_ID, "exception_type", "IOException"));
        verifyNoMoreInteractions(logger);
    }

    private void performRejected(final int expected) throws Exception {
        mvc.perform(get(PATH).header(PASSTHROUGH_HEADER, PASSTHROUGH).header(REQUEST_ID_HEADER, REQUEST_ID))
            .andExpect(status().is(expected))
            .andExpect(content().string(""));
        verify(service).getTransaction(TRANSACTION_ID);
    }

    private static Map<String, Object> logData(final int status) {
        return Map.of("status", status, "transaction_id", TRANSACTION_ID);
    }

    private static Map<String, Object> downstreamErrorData(final int downstream) {
        return Map.of("status", 500, "transaction_id", TRANSACTION_ID, "downstream_status", downstream,
            "exception_type", "IllegalStateException");
    }

    private static TransactionRetrievalException apiError(final int status) {
        return TransactionRetrievalException.downstream(status, new IllegalStateException("Private response detail"));
    }

    private HandlerMethod handlerMethod() throws NoSuchMethodException {
        return new HandlerMethod(controller, TestController.class.getDeclaredMethod("unrelated"));
    }

    private static class TestRegistry extends InterceptorRegistry {
        HandlerInterceptor[] handlers() {
            return getInterceptors().toArray(HandlerInterceptor[]::new);
        }
    }

    @RestController
    class TestController {
        @GetMapping({"/transactions/{transaction_id}/submission", "/transactions/{transactionId}/files"})
        String transactionResource(final HttpServletRequest request) {
            assertSame(transaction, request.getAttribute(TransactionInterceptor.TRANSACTION_ATTRIBUTE));
            return PROCESSED;
        }

        @GetMapping({"/healthcheck", "/form-templates", "/category-templates",
            "/company-auth-allow-list", "/private/transactions/id", "/submission/id"})
        String unrelated() {
            return PROCESSED;
        }
    }
}
