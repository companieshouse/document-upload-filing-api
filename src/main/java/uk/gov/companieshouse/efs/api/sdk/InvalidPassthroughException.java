package uk.gov.companieshouse.efs.api.sdk;

/** Distinguishes missing or malformed caller credentials from downstream failures. */
public final class InvalidPassthroughException extends Exception {
    private static final long serialVersionUID = 1L;

    InvalidPassthroughException() {
        super("Missing ERIC passthrough header");
    }

    InvalidPassthroughException(final Exception cause) {
        super("Invalid ERIC passthrough header", cause);
    }
}
