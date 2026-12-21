package uk.gov.companieshouse.efs.api.interceptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isA;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.google.api.client.http.HttpHeaders;
import com.google.api.client.http.HttpResponseException;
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
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import uk.gov.companieshouse.api.error.ApiErrorResponseException;
import uk.gov.companieshouse.api.handler.exception.URIValidationException;
import uk.gov.companieshouse.api.model.transaction.Transaction;
import uk.gov.companieshouse.efs.api.EfsApiApplication;
import uk.gov.companieshouse.efs.api.sdk.ApiClientService;
import uk.gov.companieshouse.efs.api.transactions.service.TransactionService;
import uk.gov.companieshouse.environment.exception.EnvironmentVariableException;
import uk.gov.companieshouse.logging.Logger;
import uk.gov.companieshouse.sdk.manager.ApiSdkManager;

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
    private final TransactionInterceptor interceptor = new TransactionInterceptor(service, logger);
    private final Transaction transaction = new Transaction();
    private final TestController controller = new TestController();
    private MockMvc mvc;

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
        when(service.getTransaction(TRANSACTION_ID, PASSTHROUGH)).thenReturn(transaction);

        mvc.perform(get(path).header(PASSTHROUGH_HEADER, PASSTHROUGH).header(REQUEST_ID_HEADER, REQUEST_ID))
            .andExpect(status().isOk())
            .andExpect(content().string(PROCESSED));

        verify(service).getTransaction(TRANSACTION_ID, PASSTHROUGH);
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
    void rejectsMalformedPassthroughWithoutLoggingHeader() throws Exception {
        var realService = new TransactionService(new ApiClientService());
        when(service.getTransaction(TRANSACTION_ID, "not-json"))
            .thenAnswer(invocation -> realService.getTransaction(TRANSACTION_ID, "not-json"));

        mvc.perform(get(PATH).header(PASSTHROUGH_HEADER, "not-json").header(REQUEST_ID_HEADER, REQUEST_ID))
            .andExpect(status().isUnauthorized()).andExpect(content().string(""));

        verify(logger).infoContext(REQUEST_ID, "Invalid ERIC passthrough header", logData(401));
    }

    @Test
    void omitsInvalidIdWhenPassthroughIsMissing() throws Exception {
        mvc.perform(get("/transactions/invalid@id/submission").header(REQUEST_ID_HEADER, REQUEST_ID))
            .andExpect(status().isUnauthorized());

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
    void rejectsInvalidTransactionIdBeforeLookup(final String transactionId) throws Exception {
        var request = new MockHttpServletRequest();
        request.addHeader(PASSTHROUGH_HEADER, PASSTHROUGH);
        if (transactionId != null) {
            request.setAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE,
                Map.of("transaction_id", transactionId));
        }
        var response = new MockHttpServletResponse();

        assertFalse(interceptor.preHandle(request, response, handlerMethod()));
        assertEquals(400, response.getStatus());
        assertNull(request.getAttribute(TransactionInterceptor.TRANSACTION_ATTRIBUTE));
        verify(logger).infoContext(isNull(), anyString(), eq(Map.of("status", 400)));
        verifyNoInteractions(service);
    }

    @ParameterizedTest
    @CsvSource({"400,400", "401,401", "403,403", "404,404"})
    void preservesDownstreamClientErrors(final int downstream, final int expected) throws Exception {
        when(service.getTransaction(TRANSACTION_ID, PASSTHROUGH)).thenThrow(apiError(downstream));

        performRejected(expected);

        verify(logger).infoContext(REQUEST_ID, "Transactions API returned an error",
            downstreamLogData(expected, downstream));
    }

    @ParameterizedTest
    @ValueSource(ints = {500, 502, 503})
    void mapsDownstreamServerErrorsTo500(final int downstream) throws Exception {
        when(service.getTransaction(TRANSACTION_ID, PASSTHROUGH)).thenThrow(apiError(downstream));

        performRejected(500);

        verify(logger).errorContext(eq(REQUEST_ID), eq("Transactions API returned an error"),
            isA(ApiErrorResponseException.class), eq(downstreamLogData(500, downstream)));
    }

    @Test
    void rejectsEmptyTransaction() throws Exception {
        when(service.getTransaction(TRANSACTION_ID, PASSTHROUGH)).thenReturn(null);

        performRejected(500);

        verify(logger).errorContext(eq(REQUEST_ID), anyString(), isNull(), eq(logData(500)));
    }

    @Test
    void mapsSdkUriFailureTo400() throws Exception {
        when(service.getTransaction(TRANSACTION_ID, PASSTHROUGH)).thenThrow(URIValidationException.class);

        performRejected(400);

        verify(logger).infoContext(eq(REQUEST_ID), anyString(), eq(logData(400)));
    }

    @Test
    void mapsIoFailureTo500() throws Exception {
        when(service.getTransaction(TRANSACTION_ID, PASSTHROUGH)).thenThrow(IOException.class);

        performRejected(500);

        verify(logger).errorContext(eq(REQUEST_ID), anyString(), isA(IOException.class), eq(logData(500)));
    }

    @Test
    void mapsMissingSdkConfigurationTo500() throws Exception {
        when(service.getTransaction(TRANSACTION_ID, PASSTHROUGH))
            .thenThrow(new EnvironmentVariableException("API_URL"));

        performRejected(500);

        verify(logger).errorContext(eq(REQUEST_ID), anyString(), isA(EnvironmentVariableException.class),
            eq(logData(500)));
    }

    private void performRejected(final int expected) throws Exception {
        mvc.perform(get(PATH).header(PASSTHROUGH_HEADER, PASSTHROUGH).header(REQUEST_ID_HEADER, REQUEST_ID))
            .andExpect(status().is(expected))
            .andExpect(content().string(""));
        verify(service).getTransaction(TRANSACTION_ID, PASSTHROUGH);
    }

    private static Map<String, Object> logData(final int status) {
        return Map.of("status", status, "transaction_id", TRANSACTION_ID);
    }

    private static Map<String, Object> downstreamLogData(final int status, final int downstream) {
        return Map.of("status", status, "transaction_id", TRANSACTION_ID, "downstream_status", downstream);
    }

    private static ApiErrorResponseException apiError(final int status) {
        return ApiErrorResponseException.fromHttpResponseException(
            new HttpResponseException.Builder(status, null, new HttpHeaders()).build());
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
