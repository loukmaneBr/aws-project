package com.aulara.common.observability;

import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

class CorrelationIdFilterTest {

    private final CorrelationIdFilter filter = new CorrelationIdFilter();

    @AfterEach
    void cleanup() {
        MDC.clear();
    }

    @Test
    void generatesIdWhenAbsentSetsMdcInsideChainEchoesOnResponseAndClearsAfter() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        String[] seenInsideChain = new String[1];
        MockFilterChain chain = new MockFilterChain() {
            @Override
            public void doFilter(ServletRequest req, ServletResponse res) {
                seenInsideChain[0] = MDC.get(LogFields.CORRELATION_ID);
            }
        };

        filter.doFilter(new MockHttpServletRequest(), response, chain);

        assertThat(seenInsideChain[0]).isNotBlank();
        assertThat(response.getHeader(CorrelationIds.HTTP_HEADER)).isEqualTo(seenInsideChain[0]);
        assertThat(MDC.get(LogFields.CORRELATION_ID)).isNull(); // cleared in finally
    }

    @Test
    void honorsValidIncomingId() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(CorrelationIds.HTTP_HEADER, "incoming-flow-1");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        assertThat(response.getHeader(CorrelationIds.HTTP_HEADER)).isEqualTo("incoming-flow-1");
    }

    @Test
    void replacesIllegalIncomingId() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(CorrelationIds.HTTP_HEADER, "bad id\nwith break");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        String echoed = response.getHeader(CorrelationIds.HTTP_HEADER);
        assertThat(echoed).doesNotContain(" ", "\n");
    }
}
