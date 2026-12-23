package uk.gov.companieshouse.efs.api.sdk;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;

import com.fasterxml.jackson.core.io.JsonEOFException;
import java.io.IOException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import uk.gov.companieshouse.api.ApiClient;
import uk.gov.companieshouse.sdk.manager.ApiSdkManager;

@SpringJUnitWebConfig(ApiClientProvider.class)
class ApiClientProviderTest {
    private static final String HEADER = ApiSdkManager.getEricPassthroughTokenHeader();
    private static final String FIRST = "{\"access_token\":\"first\"}";
    private static final String SECOND = "{\"access_token\":\"second\",\"token_type\":\"Bearer\"}";
    private final ApiClientProvider provider;
    private MockedStatic<ApiSdkManager> manager;

    @Autowired
    ApiClientProviderTest(final ApiClientProvider provider) {
        this.provider = provider;
    }

    @BeforeEach
    void setUp() {
        manager = mockStatic(ApiSdkManager.class);
        manager.when(ApiSdkManager::getEricPassthroughTokenHeader).thenReturn(HEADER);
    }

    @AfterEach
    void tearDown() {
        manager.close();
    }

    @Test
    void rejectsDirectAccessWithoutHeader() {
        assertThrows(InvalidPassthroughException.class, provider::getApiClient);
        manager.verify(ApiSdkManager::getEricPassthroughTokenHeader);
        manager.verifyNoMoreInteractions();
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "{}", "not-json", "{\"access_token\":null}", "{\"access_token\":\" \"}",
            "{\"access_token\":123}", "{\"access_token\":\"first\",\"access_token\":null}", FIRST + " null"})
    void rejectsUnusableCredentialsBeforeClientCreation(final String header,
            @Autowired final MockHttpServletRequest request) {
        request.addHeader(HEADER, header);

        assertThrows(InvalidPassthroughException.class, provider::getApiClient);
        manager.verify(ApiSdkManager::getEricPassthroughTokenHeader);
        manager.verifyNoMoreInteractions();
    }

    @Test
    void translatesSdkHeaderDecodingErrors(@Autowired final MockHttpServletRequest request) {
        request.addHeader(HEADER, FIRST);
        var cause = new JsonEOFException(null, null, "Invalid header");
        manager.when(() -> ApiSdkManager.getSDK(FIRST)).thenThrow(cause);
        assertSame(cause, assertThrows(InvalidPassthroughException.class, provider::getApiClient).getCause());
    }

    @Test
    void propagatesClientCreationIoFailure(@Autowired final MockHttpServletRequest request) {
        request.addHeader(HEADER, FIRST);
        var failure = new IOException("Client creation failed");
        manager.when(() -> ApiSdkManager.getSDK(FIRST)).thenThrow(failure);
        assertSame(failure, assertThrows(IOException.class, provider::getApiClient));
    }

    @Test
    void readsHeaderOnceAndIsolatesRequests(@Autowired final MockHttpServletRequest request) throws Exception {
        var first = mock(ApiClient.class);
        var second = mock(ApiClient.class);
        request.addHeader(HEADER, FIRST);
        manager.when(() -> ApiSdkManager.getSDK(FIRST)).thenReturn(first);
        manager.when(() -> ApiSdkManager.getSDK(SECOND)).thenReturn(second);
        provider.validatePresence();
        request.removeHeader(HEADER);
        assertSame(first, provider.getApiClient());

        var previous = RequestContextHolder.currentRequestAttributes();
        var next = new MockHttpServletRequest();
        next.addHeader(HEADER, SECOND);
        try {
            RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(next));
            assertSame(second, provider.getApiClient());
        } finally {
            RequestContextHolder.setRequestAttributes(previous);
        }
    }
}
