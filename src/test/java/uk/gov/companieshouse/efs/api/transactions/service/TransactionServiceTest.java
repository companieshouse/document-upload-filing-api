package uk.gov.companieshouse.efs.api.transactions.service;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.core.JsonProcessingException;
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
import uk.gov.companieshouse.api.handler.transaction.TransactionsResourceHandler;
import uk.gov.companieshouse.api.handler.transaction.request.TransactionsGet;
import uk.gov.companieshouse.api.model.ApiResponse;
import uk.gov.companieshouse.api.model.transaction.Transaction;
import uk.gov.companieshouse.efs.api.sdk.ApiClientService;
import uk.gov.companieshouse.efs.api.transactions.service.TransactionService.InvalidPassthroughException;

@ExtendWith(MockitoExtension.class)
class TransactionServiceTest {
    private static final String TRANSACTION_ID = "037115-202415-091081";
    private static final String TRANSACTION_URI = "/transactions/" + TRANSACTION_ID;
    private static final String PASSTHROUGH = "caller";

    @Mock
    private ApiClientService apiClientService;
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
        service = new TransactionService(apiClientService);
    }

    @Test
    void retrievesOriginalTransactionOnceWithCallerHeader() throws Exception {
        var transaction = new Transaction();
        stubLookup();
        when(response.getData()).thenReturn(transaction);

        assertSame(transaction, service.getTransaction(TRANSACTION_ID, PASSTHROUGH));
        verify(lookup).execute();
    }

    @Test
    void returnsNullWhenResponseHasNoData() throws Exception {
        stubLookup();
        when(response.getData()).thenReturn(null);

        assertNull(service.getTransaction(TRANSACTION_ID, PASSTHROUGH));
    }

    @Test
    void wrapsPassthroughDecodingFailureAsInvalidPassthrough() throws Exception {
        JsonProcessingException failure = new JsonEOFException(null, null, "Invalid passthrough");
        when(apiClientService.getApiClient(PASSTHROUGH)).thenThrow(failure);

        var thrown = assertThrows(InvalidPassthroughException.class,
            () -> service.getTransaction(TRANSACTION_ID, PASSTHROUGH));

        assertSame(failure, thrown.getCause());
        verifyNoInteractions(client);
    }

    @Test
    void propagatesClientCreationIoFailureUnwrapped() throws Exception {
        var failure = new IOException("Client creation failed");
        when(apiClientService.getApiClient(PASSTHROUGH)).thenThrow(failure);

        var thrown = assertThrows(IOException.class, () -> service.getTransaction(TRANSACTION_ID, PASSTHROUGH));

        assertSame(failure, thrown);
        verifyNoInteractions(client);
    }

    @Test
    void propagatesDownstreamApiError() throws Exception {
        var failure = ApiErrorResponseException.fromHttpResponseException(
            new HttpResponseException.Builder(HttpServletResponse.SC_NOT_FOUND, null, new HttpHeaders()).build());
        when(apiClientService.getApiClient(PASSTHROUGH)).thenReturn(client);
        when(client.transactions()).thenReturn(handler);
        when(handler.get(TRANSACTION_URI)).thenReturn(lookup);
        when(lookup.execute()).thenThrow(failure);

        var thrown = assertThrows(ApiErrorResponseException.class,
            () -> service.getTransaction(TRANSACTION_ID, PASSTHROUGH));

        assertSame(failure, thrown);
    }

    private void stubLookup() throws Exception {
        when(apiClientService.getApiClient(PASSTHROUGH)).thenReturn(client);
        when(client.transactions()).thenReturn(handler);
        when(handler.get(TRANSACTION_URI)).thenReturn(lookup);
        when(lookup.execute()).thenReturn(response);
    }
}
