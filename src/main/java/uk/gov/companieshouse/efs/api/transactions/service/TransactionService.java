package uk.gov.companieshouse.efs.api.transactions.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import java.io.IOException;
import org.springframework.stereotype.Service;
import uk.gov.companieshouse.api.ApiClient;
import uk.gov.companieshouse.api.handler.exception.URIValidationException;
import uk.gov.companieshouse.api.model.transaction.Transaction;
import uk.gov.companieshouse.efs.api.sdk.ApiClientService;

/**
 * Retrieves transactions from the Transactions API using the caller's ERIC passthrough context.
 */
@Service
public class TransactionService {
    private static final String TRANSACTIONS_URI = "/transactions/";
    private final ApiClientService apiClientService;

    public TransactionService(final ApiClientService apiClientService) {
        this.apiClientService = apiClientService;
    }

    /**
     * Retrieves a transaction using the public SDK's {@code GET /transactions/{transaction_id}} endpoint.
     *
     * @param transactionId the transaction ID, which must be a single URI path segment
     * @param passthrough the ERIC passthrough header value forwarded to the Transactions API
     * @return the transaction, or {@code null} if the response contained no data
     * @throws IOException if the SDK client cannot be created or the Transactions API request fails
     * @throws URIValidationException if the SDK rejects the request URI
     */
    public Transaction getTransaction(final String transactionId, final String passthrough)
        throws IOException, URIValidationException {
        ApiClient client;
        try {
            client = apiClientService.getApiClient(passthrough);
        } catch (JsonProcessingException ex) {
            throw new InvalidPassthroughException(ex);
        }
        return client.transactions().get(TRANSACTIONS_URI + transactionId).execute().getData();
    }

    /** Distinguishes caller header decoding failures from downstream response parsing failures. */
    public static final class InvalidPassthroughException extends IOException {
        private static final long serialVersionUID = 1L;

        private InvalidPassthroughException(final JsonProcessingException cause) {
            super("Invalid ERIC passthrough header", cause);
        }
    }
}
