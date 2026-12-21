package uk.gov.companieshouse.efs.api.interceptor;

import static jakarta.servlet.http.HttpServletResponse.SC_BAD_REQUEST;
import static jakarta.servlet.http.HttpServletResponse.SC_FORBIDDEN;
import static jakarta.servlet.http.HttpServletResponse.SC_INTERNAL_SERVER_ERROR;
import static jakarta.servlet.http.HttpServletResponse.SC_NOT_FOUND;
import static jakarta.servlet.http.HttpServletResponse.SC_UNAUTHORIZED;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import org.jspecify.annotations.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;
import uk.gov.companieshouse.api.error.ApiErrorResponseException;
import uk.gov.companieshouse.api.handler.exception.URIValidationException;
import uk.gov.companieshouse.api.model.transaction.Transaction;
import uk.gov.companieshouse.efs.api.transactions.service.TransactionService;
import uk.gov.companieshouse.efs.api.transactions.service.TransactionService.InvalidPassthroughException;
import uk.gov.companieshouse.environment.exception.EnvironmentVariableException;
import uk.gov.companieshouse.logging.Logger;
import uk.gov.companieshouse.sdk.manager.ApiSdkManager;

/**
 * Retrieves the transaction for transaction-scoped requests before controller processing.
 *
 * <p>On success, the unmodified {@link Transaction} is exposed as the {@value #TRANSACTION_ATTRIBUTE}
 * request attribute. Otherwise, the request is rejected with 400, 401, 403, 404 or 500 and the
 * controller is not invoked.</p>
 */
@Component("documentUploadTransactionInterceptor")
public class TransactionInterceptor implements HandlerInterceptor {
    public static final String TRANSACTION_ATTRIBUTE = "transaction";

    private static final String TRANSACTION_ID = "transaction_id";
    private static final String TRANSACTION_ID_ALIAS = "transactionId";
    private static final String STATUS = "status";
    private static final Set<Integer> PRESERVED_STATUSES = Set.of(SC_BAD_REQUEST, SC_UNAUTHORIZED, SC_FORBIDDEN,
        SC_NOT_FOUND);
    // Path variables are URL-decoded, so restrict the ID to unreserved URI characters before it is appended to
    // the downstream path. This prevents characters such as '/', '?', '#' or '..' from altering the request.
    private static final Pattern PATH_SEGMENT = Pattern.compile("(?!\\.{1,2}$)[A-Za-z0-9._~-]+");

    private final TransactionService transactionService;
    private final Logger logger;

    /**
     * Constructor for TransactionInterceptor.
     *
     * @param transactionService retrieves transactions from the Transactions API
     * @param logger the configured logger
     */
    public TransactionInterceptor(final TransactionService transactionService, final Logger logger) {
        this.transactionService = transactionService;
        this.logger = logger;
    }

    @Override
    public boolean preHandle(final @NonNull HttpServletRequest request, final @NonNull HttpServletResponse response,
        final @NonNull Object handler) {
        // Leave unmapped routes, such as static resources, to Spring's normal 404 handling.
        if (!(handler instanceof HandlerMethod)) {
            return true;
        }
        String requestId = request.getHeader(ApiSdkManager.getXRequestIdHeader());
        String passthrough = request.getHeader(ApiSdkManager.getEricPassthroughTokenHeader());
        String transactionId = getTransactionId(request);

        if (!StringUtils.hasText(passthrough)) {
            return reject(response, new Failure(requestId, transactionId, SC_UNAUTHORIZED,
                "Missing ERIC passthrough header", null));
        }
        if (!PATH_SEGMENT.matcher(transactionId).matches()) {
            return reject(response, new Failure(requestId, transactionId, SC_BAD_REQUEST,
                "Missing or invalid transaction ID", null));
        }
        return retrieveTransaction(request, response, requestId, transactionId, passthrough);
    }

    private boolean retrieveTransaction(final HttpServletRequest request, final HttpServletResponse response,
        final String requestId, final String transactionId, final String passthrough) {
        try {
            Transaction transaction = transactionService.getTransaction(transactionId, passthrough);
            if (transaction == null) {
                return reject(response, new Failure(requestId, transactionId, SC_INTERNAL_SERVER_ERROR,
                    "Empty transaction response", null));
            }
            request.setAttribute(TRANSACTION_ATTRIBUTE, transaction);
            logger.infoContext(requestId, "Transaction retrieved successfully", Map.of(TRANSACTION_ID, transactionId));
            return true;
        } catch (InvalidPassthroughException ex) {
            return reject(response, new Failure(requestId, transactionId, SC_UNAUTHORIZED,
                "Invalid ERIC passthrough header", ex));
        } catch (ApiErrorResponseException ex) {
            int downstreamStatus = ex.getStatusCode();
            int status = PRESERVED_STATUSES.contains(downstreamStatus) ? downstreamStatus : SC_INTERNAL_SERVER_ERROR;
            return reject(response, new Failure(requestId, transactionId, status,
                "Transactions API returned an error", ex));
        } catch (URIValidationException ex) {
            return reject(response, new Failure(requestId, transactionId, SC_BAD_REQUEST,
                "Invalid transaction URI", ex));
        } catch (IOException | EnvironmentVariableException ex) {
            return reject(response, new Failure(requestId, transactionId, SC_INTERNAL_SERVER_ERROR,
                "Transaction lookup failed", ex));
        }
    }

    private static String getTransactionId(final HttpServletRequest request) {
        if (request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE) instanceof Map<?, ?> variables) {
            Object transactionId = variables.get(TRANSACTION_ID);
            return Objects.toString(transactionId != null ? transactionId : variables.get(TRANSACTION_ID_ALIAS), "");
        }
        return "";
    }

    private boolean reject(final HttpServletResponse response, final Failure failure) {
        Map<String, Object> data = new HashMap<>();
        data.put(STATUS, failure.status());
        if (PATH_SEGMENT.matcher(failure.transactionId()).matches()) {
            data.put(TRANSACTION_ID, failure.transactionId());
        }
        if (failure.cause() instanceof ApiErrorResponseException apiError) {
            data.put("downstream_status", apiError.getStatusCode());
        }
        if (failure.status() >= SC_INTERNAL_SERVER_ERROR) {
            logger.errorContext(failure.requestId(), failure.reason(), failure.cause(), data);
        } else {
            logger.infoContext(failure.requestId(), failure.reason(), data);
        }
        response.setStatus(failure.status());
        return false;
    }

    private record Failure(String requestId, String transactionId, int status, String reason, Exception cause) {
    }
}
