package uk.gov.companieshouse.efs.api.transactions.service;

import java.io.IOException;
import org.springframework.stereotype.Service;
import uk.gov.companieshouse.api.error.ApiErrorResponseException;
import uk.gov.companieshouse.api.handler.exception.URIValidationException;
import uk.gov.companieshouse.api.model.transaction.Transaction;
import uk.gov.companieshouse.efs.api.sdk.ApiClientProvider;
import uk.gov.companieshouse.efs.api.sdk.InvalidPassthroughException;
import uk.gov.companieshouse.efs.api.transactions.service.TransactionRetrievalException.Reason;
import uk.gov.companieshouse.environment.exception.EnvironmentVariableException;

/**
 * Retrieves transactions from the Transactions API using the caller's ERIC passthrough context.
 */
@Service
public class TransactionService {
    private static final String TRANSACTIONS_URI = "/transactions/";
    private final ApiClientProvider provider;

    public TransactionService(final ApiClientProvider provider) {
        this.provider = provider;
    }

    /**
     * Retrieves a transaction using the public SDK's {@code GET /transactions/{transaction_id}} endpoint.
     *
     * @param transactionId the transaction ID, which must be a single URI path segment
     * @return the non-null transaction
     * @throws InvalidPassthroughException if caller credentials are missing or malformed
     * @throws TransactionRetrievalException if lookup fails or the response contains no transaction
     */
    public Transaction getTransaction(final String transactionId)
        throws InvalidPassthroughException, TransactionRetrievalException {
        try {
            var response = provider.getApiClient().transactions().get(TRANSACTIONS_URI + transactionId).execute();
            Transaction transaction = response == null ? null : response.getData();
            if (transaction == null) {
                throw TransactionRetrievalException.of(Reason.EMPTY, null);
            }
            return transaction;
        } catch (ApiErrorResponseException ex) {
            throw TransactionRetrievalException.downstream(ex.getStatusCode(), ex);
        } catch (URIValidationException ex) {
            throw TransactionRetrievalException.of(Reason.INVALID_URI, ex);
        } catch (IOException | EnvironmentVariableException ex) {
            throw TransactionRetrievalException.of(Reason.LOOKUP, ex);
        }
    }
}
