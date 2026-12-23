package uk.gov.companieshouse.efs.api.sdk;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.databind.json.JsonMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.context.annotation.RequestScope;
import uk.gov.companieshouse.api.ApiClient;
import uk.gov.companieshouse.sdk.manager.ApiSdkManager;

/** Supplies authenticated clients using the current request's ERIC passthrough header. */
@Component
@RequestScope
public class ApiClientProvider {
    private static final ObjectReader HEADER_READER = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY, DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build().reader();

    private final String passthrough;

    /** Reads the ERIC passthrough header once per request. */
    public ApiClientProvider(final HttpServletRequest request) {
        this.passthrough = request.getHeader(ApiSdkManager.getEricPassthroughTokenHeader());
    }

    /** Checks for credentials without decoding them or creating a client. */
    public void validatePresence() throws InvalidPassthroughException {
        if (!StringUtils.hasText(passthrough)) {
            throw new InvalidPassthroughException();
        }
    }

    /** Creates a client, rejecting missing or malformed credentials. */
    public ApiClient getApiClient() throws IOException, InvalidPassthroughException {
        validatePresence();
        try {
            // The SDK can fall back to application credentials if the decoded token is null.
            var credentials = HEADER_READER.readTree(passthrough);
            if (!StringUtils.hasText(credentials.path("access_token").textValue())) {
                throw new InvalidPassthroughException(null);
            }
            return ApiSdkManager.getSDK(passthrough);
        } catch (JsonProcessingException ex) {
            throw new InvalidPassthroughException(ex);
        }
    }
}
