package uk.gov.companieshouse.efs.api.transactions.service;

/** Transaction lookup failure with the original downstream status when available. */
public final class TransactionRetrievalException extends Exception {
    private static final long serialVersionUID = 1L;
    private final Reason reason;
    private final Integer downstreamStatus;

    /** Reason a transaction could not be retrieved, each carrying its own log/response message. */
    public enum Reason {
        EMPTY("Empty transaction response"),
        INVALID_URI("Invalid transaction URI"),
        LOOKUP("Transaction lookup failed"),
        DOWNSTREAM("Transactions API returned an error");

        private final String message;

        Reason(final String message) {
            this.message = message;
        }
    }

    private TransactionRetrievalException(final Reason reason, final Integer downstreamStatus,
        final Exception cause) {
        super(reason.message, cause);
        this.reason = reason;
        this.downstreamStatus = downstreamStatus;
    }

    /**
     * Creates an exception for any reason other than {@link Reason#DOWNSTREAM}, which requires a status and must
     * be created with {@link #downstream(int, Exception)} instead.
     *
     * @param reason the reason the transaction could not be retrieved; must not be {@link Reason#DOWNSTREAM}
     * @param cause the underlying failure, or {@code null} if there is none
     * @return the exception with the given reason
     * @throws IllegalArgumentException if {@code reason} is {@link Reason#DOWNSTREAM}
     */
    public static TransactionRetrievalException of(final Reason reason, final Exception cause) {
        if (reason == Reason.DOWNSTREAM) {
            throw new IllegalArgumentException("Downstream status required; use downstream(int, Exception)");
        }
        return new TransactionRetrievalException(reason, null, cause);
    }

    /**
     * Creates an exception for an error response returned by the Transactions API.
     *
     * @param downstreamStatus the HTTP status returned by the Transactions API
     * @param cause the underlying API error response
     * @return the exception with {@link Reason#DOWNSTREAM}
     */
    public static TransactionRetrievalException downstream(final int downstreamStatus, final Exception cause) {
        return new TransactionRetrievalException(Reason.DOWNSTREAM, downstreamStatus, cause);
    }

    /**
     * @return the reason the transaction could not be retrieved
     */
    public Reason getReason() {
        return reason;
    }

    /**
     * @return the HTTP status returned by the Transactions API when {@link #getReason()} is
     *     {@link Reason#DOWNSTREAM}, otherwise {@code null}
     */
    public Integer getDownstreamStatus() {
        return downstreamStatus;
    }
}
