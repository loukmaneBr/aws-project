package com.aulara.common.security;

import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.http.client.MockClientHttpResponse;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;

class InternalAuthFilterTest {

    private static final String SECRET = "s3cr3t-shared-key";
    private final ObjectMapper objectMapper = new ObjectMapper();

    private MockFilterChain recordingChain(boolean[] reached) {
        return new MockFilterChain() {
            @Override
            public void doFilter(ServletRequest req, ServletResponse res) {
                reached[0] = true;
            }
        };
    }

    private MockHttpServletRequest internalRequest(String key) {
        MockHttpServletRequest request = new MockHttpServletRequest("DELETE", "/internal/purge");
        request.setRequestURI("/internal/purge");
        if (key != null) {
            request.addHeader(SecurityHeaders.INTERNAL_KEY, key);
        }
        return request;
    }

    @Test
    void disabledWhenNoSecretConfigured_allowsInternalWithoutKey() throws Exception {
        InternalAuthFilter filter = new InternalAuthFilter("", objectMapper);
        boolean[] reached = {false};
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(internalRequest(null), response, recordingChain(reached));

        assertThat(reached[0]).isTrue();
        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    void enabledAndMissingKey_rejectsWith401() throws Exception {
        InternalAuthFilter filter = new InternalAuthFilter(SECRET, objectMapper);
        boolean[] reached = {false};
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(internalRequest(null), response, recordingChain(reached));

        assertThat(reached[0]).isFalse();
        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentAsString()).contains("service key");
    }

    @Test
    void enabledAndWrongKey_rejectsWith401() throws Exception {
        InternalAuthFilter filter = new InternalAuthFilter(SECRET, objectMapper);
        boolean[] reached = {false};
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(internalRequest("not-the-key"), response, recordingChain(reached));

        assertThat(reached[0]).isFalse();
        assertThat(response.getStatus()).isEqualTo(401);
    }

    @Test
    void enabledAndCorrectKey_passesThrough() throws Exception {
        InternalAuthFilter filter = new InternalAuthFilter(SECRET, objectMapper);
        boolean[] reached = {false};
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(internalRequest(SECRET), response, recordingChain(reached));

        assertThat(reached[0]).isTrue();
        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    void enabledButNonInternalPath_isNeverGuarded() throws Exception {
        InternalAuthFilter filter = new InternalAuthFilter(SECRET, objectMapper);
        boolean[] reached = {false};
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/charges");
        request.setRequestURI("/api/charges"); // no internal key at all
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, recordingChain(reached));

        assertThat(reached[0]).isTrue();
        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    void interceptorAttachesKeyWhenConfigured() throws Exception {
        MockClientHttpRequest request = new MockClientHttpRequest();
        new InternalKeyInterceptor(SECRET).intercept(request, new byte[0],
                (req, body) -> new MockClientHttpResponse(new byte[0], HttpStatus.OK));
        assertThat(request.getHeaders().getFirst(SecurityHeaders.INTERNAL_KEY)).isEqualTo(SECRET);
    }

    @Test
    void interceptorOmitsKeyWhenNoSecret() throws Exception {
        MockClientHttpRequest request = new MockClientHttpRequest();
        new InternalKeyInterceptor("").intercept(request, new byte[0],
                (req, body) -> new MockClientHttpResponse(new byte[0], HttpStatus.OK));
        assertThat(request.getHeaders().containsHeader(SecurityHeaders.INTERNAL_KEY)).isFalse();
    }
}
