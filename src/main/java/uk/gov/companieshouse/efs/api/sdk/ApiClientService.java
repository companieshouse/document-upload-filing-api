package uk.gov.companieshouse.efs.api.sdk;

import java.io.IOException;
import org.springframework.stereotype.Service;
import uk.gov.companieshouse.api.ApiClient;
import uk.gov.companieshouse.sdk.manager.ApiSdkManager;

/** Creates public API clients using the caller's ERIC passthrough context. */
@Service
public class ApiClientService {

    /**
     * Creates a public API client authorised with the caller's ERIC passthrough header.
     *
     * @param passthrough the caller's ERIC passthrough header
     * @return a public API client for the current request
     * @throws IOException if the SDK cannot create the client
     */
    public ApiClient getApiClient(final String passthrough) throws IOException {
        return ApiSdkManager.getSDK(passthrough);
    }
}
