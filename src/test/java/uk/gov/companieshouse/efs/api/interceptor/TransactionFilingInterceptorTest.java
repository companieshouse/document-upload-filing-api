package uk.gov.companieshouse.efs.api.interceptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.servlet.HandlerMapping;
import uk.gov.companieshouse.efs.api.submissions.repository.SubmissionRepository;

class TransactionFilingInterceptorTest {

    static Stream<Object> invalidPathVariables() {
        return Stream.of("not-a-map", Map.of(), Map.of("submissionId", "submission-123"));
    }

    @ParameterizedTest
    @MethodSource("invalidPathVariables")
    void rejectsRequestsWithoutBothPathVariables(Object variables) {
        var repository = mock(SubmissionRepository.class);
        var request = new MockHttpServletRequest();
        request.setAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE, variables);
        var response = new MockHttpServletResponse();
        var interceptor = new TransactionFilingInterceptor(repository);

        assertFalse(interceptor.preHandle(request, response, new Object()));
        assertEquals(HttpServletResponse.SC_NOT_FOUND, response.getStatus());
        verifyNoInteractions(repository);
    }
}
