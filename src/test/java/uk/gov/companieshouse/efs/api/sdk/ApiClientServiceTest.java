package uk.gov.companieshouse.efs.api.sdk;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;

import java.io.IOException;
import org.junit.jupiter.api.Test;
import uk.gov.companieshouse.api.ApiClient;
import uk.gov.companieshouse.sdk.manager.ApiSdkManager;

class ApiClientServiceTest {
    private static final String PASSTHROUGH = "caller";

    private final ApiClientService service = new ApiClientService();

    @Test
    void shouldReturnApiClientUsingPassthroughHeader() throws IOException {
        var client = mock(ApiClient.class);
        try (var manager = mockStatic(ApiSdkManager.class)) {
            manager.when(() -> ApiSdkManager.getSDK(PASSTHROUGH)).thenReturn(client);

            assertSame(client, service.getApiClient(PASSTHROUGH));
        }
    }

    @Test
    void shouldPropagateIOExceptionWhenClientCreationFails() {
        var failure = new IOException("Client creation failed");
        try (var manager = mockStatic(ApiSdkManager.class)) {
            manager.when(() -> ApiSdkManager.getSDK(PASSTHROUGH)).thenThrow(failure);

            var thrown = assertThrows(IOException.class, () -> service.getApiClient(PASSTHROUGH));
            assertSame(failure, thrown);
        }
    }
}
