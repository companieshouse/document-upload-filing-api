package uk.gov.companieshouse.efs.api.transactions.service;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.companieshouse.api.InternalApiClient;
import uk.gov.companieshouse.api.handler.transaction.TransactionsResourceHandler;
import uk.gov.companieshouse.api.handler.transaction.request.TransactionsGet;
import uk.gov.companieshouse.api.model.ApiResponse;
import uk.gov.companieshouse.api.model.transaction.Transaction;
import uk.gov.companieshouse.sdk.manager.ApiSdkManager;

@ExtendWith(MockitoExtension.class)
class TransactionServiceTest {
    @Mock
    private InternalApiClient client;
    @Mock
    private TransactionsResourceHandler handler;
    @Mock
    private TransactionsGet lookup;
    @Mock
    private ApiResponse<Transaction> response;

    @Test
    void retrievesOriginalTransactionOnceWithCallerHeader() throws Exception {
        var transaction = new Transaction();
        try (var manager = mockStatic(ApiSdkManager.class)) {
            manager.when(() -> ApiSdkManager.getPrivateSDK("caller")).thenReturn(client);
            when(client.transactions()).thenReturn(handler);
            when(handler.get("/transactions/037115-202415-091081")).thenReturn(lookup);
            when(lookup.execute()).thenReturn(response);
            when(response.getData()).thenReturn(transaction);

            assertSame(transaction, new TransactionService().getTransaction("037115-202415-091081", "caller"));
            verify(lookup).execute();
        }
    }
}
