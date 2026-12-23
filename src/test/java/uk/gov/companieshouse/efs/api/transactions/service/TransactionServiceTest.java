package uk.gov.companieshouse.efs.api.transactions.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.core.io.JsonEOFException;
import com.google.api.client.http.HttpHeaders;
import com.google.api.client.http.HttpResponseException;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.companieshouse.api.ApiClient;
import uk.gov.companieshouse.api.error.ApiErrorResponseException;
import uk.gov.companieshouse.api.handler.exception.URIValidationException;
import uk.gov.companieshouse.api.handler.transaction.TransactionsResourceHandler;
import uk.gov.companieshouse.api.handler.transaction.request.TransactionsGet;
import uk.gov.companieshouse.api.model.ApiResponse;
import uk.gov.companieshouse.api.model.transaction.Transaction;
import uk.gov.companieshouse.efs.api.sdk.ApiClientProvider;
import uk.gov.companieshouse.efs.api.transactions.service.TransactionRetrievalException.Reason;
import uk.gov.companieshouse.environment.exception.EnvironmentVariableException;

@ExtendWith(MockitoExtension.class)
class TransactionServiceTest {
    private static final String TRANSACTION_ID = "037115-202415-091081";
    private static final String TRANSACTION_URI = "/transactions/" + TRANSACTION_ID;

    @Mock
    private ApiClientProvider provider;
    @Mock
    private ApiClient client;
    @Mock
    private TransactionsResourceHandler handler;
    @Mock
    private TransactionsGet lookup;
    @Mock
    private ApiResponse<Transaction> response;

    private TransactionService service;

    @BeforeEach
    void setUp() {
        service = new TransactionService(provider);
    }

    @Test
    void retrievesOriginalTransactionOnce() throws Exception {
        var transaction = new Transaction();
        stubLookup();
        when(response.getData()).thenReturn(transaction);

        assertSame(transaction, service.getTransaction(TRANSACTION_ID));
        verify(lookup).execute();
    }

    @Test
    void rejectsMissingResponse() throws Exception {
        stubRequest();
        when(lookup.execute()).thenReturn(null);
        assertEquals(Reason.EMPTY, failure().getReason());
    }

    @Test
    void requiresStatusForDownstreamErrors() {
        assertThrows(IllegalArgumentException.class, () -> TransactionRetrievalException.of(Reason.DOWNSTREAM, null));
    }

    @Test
    void rejectsResponseWithoutData() throws Exception {
        stubLookup();
        when(response.getData()).thenReturn(null);

        assertEquals(Reason.EMPTY, failure().getReason());
    }

    @Test
    void preservesSdkWrappedResponseDecodingFailure() throws Exception {
        stubRequest();
        var sdkFailure = ApiErrorResponseException.fromIOException(new JsonEOFException(null, null, "Invalid response"));
        when(lookup.execute()).thenThrow(sdkFailure);

        var thrown = failure();
        assertEquals(Reason.DOWNSTREAM, thrown.getReason());
        assertEquals(HttpServletResponse.SC_INTERNAL_SERVER_ERROR, thrown.getDownstreamStatus());
        assertSame(sdkFailure, thrown.getCause());
    }

    @Test
    void translatesInvalidUri() throws Exception {
        stubRequest();
        when(lookup.execute()).thenThrow(URIValidationException.class);
        assertEquals(Reason.INVALID_URI, failure().getReason());
    }

    @Test
    void translatesMissingConfiguration() throws Exception {
        when(provider.getApiClient()).thenThrow(new EnvironmentVariableException("API_URL"));
        assertEquals(Reason.LOOKUP, failure().getReason());
    }

    @Test
    void retainsClientCreationIoFailure() throws Exception {
        var failure = new IOException("Client creation failed");
        when(provider.getApiClient()).thenThrow(failure);

        assertSame(failure, failure().getCause());
        verifyNoInteractions(client);
    }

    @Test
    void propagatesDownstreamApiError() throws Exception {
        var failure = ApiErrorResponseException.fromHttpResponseException(
            new HttpResponseException.Builder(HttpServletResponse.SC_NOT_FOUND, null, new HttpHeaders()).build());
        stubRequest();
        when(lookup.execute()).thenThrow(failure);

        var thrown = failure();

        assertSame(failure, thrown.getCause());
        assertEquals(HttpServletResponse.SC_NOT_FOUND, thrown.getDownstreamStatus());
    }

    private TransactionRetrievalException failure() {
        return assertThrows(TransactionRetrievalException.class, () -> service.getTransaction(TRANSACTION_ID));
    }

    private void stubLookup() throws Exception {
        stubRequest();
        when(lookup.execute()).thenReturn(response);
    }

    private void stubRequest() throws Exception {
        when(provider.getApiClient()).thenReturn(client);
        when(client.transactions()).thenReturn(handler);
        when(handler.get(TRANSACTION_URI)).thenReturn(lookup);
    }
}
