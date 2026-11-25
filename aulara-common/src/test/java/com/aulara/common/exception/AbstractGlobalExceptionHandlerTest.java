package com.aulara.common.exception;

import com.aulara.common.error.ApiError;
import jakarta.validation.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class AbstractGlobalExceptionHandlerTest {

    /** Concrete, empty subclass exactly as each service will declare it. */
    static class TestHandler extends AbstractGlobalExceptionHandler {
    }

    private final TestHandler handler = new TestHandler();

    private MockHttpServletRequest request(String uri) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRequestURI(uri);
        return request;
    }

    @Test
    void notFoundProducesStandardEnvelope() {
        ResponseEntity<ApiError> response =
                handler.handleNotFound(new ResourceNotFoundException("User", 42L), request("/api/users/42"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        ApiError body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.status()).isEqualTo(404);
        assertThat(body.message()).isEqualTo("User not found with id: 42");
        assertThat(body.path()).isEqualTo("/api/users/42");
        assertThat(body.timestamp()).isNotNull();
        assertThat(body.fieldErrors()).isEmpty();
    }

    @Test
    void conflictMapsTo409() {
        var response = handler.handleConflict(new ConflictException("Email already exists"), request("/api/users"));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().status()).isEqualTo(409);
    }

    @Test
    void badRequestMapsTo400() {
        var response = handler.handleBadRequest(new BadRequestException("bad"), request("/x"));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void forbiddenMapsTo403() {
        var response = handler.handleForbidden(new ForbiddenException("denied"), request("/x"));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void constraintViolationMapsTo400WithEmptyFields() {
        var response = handler.handleConstraintViolation(
                new ConstraintViolationException("invalid", Set.of()), request("/x"));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().status()).isEqualTo(400);
        assertThat(response.getBody().fieldErrors()).isEmpty();
    }
}
