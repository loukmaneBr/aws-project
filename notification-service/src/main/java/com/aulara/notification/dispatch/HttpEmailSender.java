package com.aulara.notification.dispatch;

import com.aulara.common.observability.LogSanitizer;
import com.aulara.notification.config.EmailProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.util.Map;

/**
 * Provider-neutral transactional-email adapter (Open Decision 5): POSTs the common
 * {@code {from,to,subject,html}} JSON shape to {@code providerBaseUrl + sendPath} with a bearer key —
 * the contract shared by Resend/Postmark/SendGrid-style APIs, so the concrete provider is a config
 * choice, not a code change. Active only when {@code aulara.email.enabled=true}; a non-2xx or
 * transport error throws {@link EmailSendException} for the dispatch listener to retry/DLQ.
 *
 * <p>Security (§924): the recipient address is masked in logs — no PII leaks to the log stream.
 */
@Component
@ConditionalOnProperty(name = "aulara.email.enabled", havingValue = "true")
public class HttpEmailSender implements EmailSender {

    private static final Logger log = LoggerFactory.getLogger(HttpEmailSender.class);

    private final EmailProperties props;
    private final RestClient client;

    public HttpEmailSender(EmailProperties props) {
        this.props = props;
        this.client = RestClient.builder()
                .baseUrl(props.getProviderBaseUrl())
                .requestFactory(new JdkClientHttpRequestFactory())
                .build();
    }

    @Override
    public void send(EmailMessage message) {
        Map<String, Object> body = Map.of(
                "from", from(),
                "to", message.to(),
                "subject", message.subject(),
                "html", message.html());
        try {
            client.post().uri(props.getSendPath())
                    .header("Authorization", "Bearer " + props.getApiKey())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientResponseException e) {
            throw new EmailSendException(
                    "provider returned " + e.getStatusCode().value() + " for " + LogSanitizer.maskEmail(message.to()), e);
        } catch (RuntimeException e) {
            throw new EmailSendException("provider call failed for " + LogSanitizer.maskEmail(message.to()), e);
        }
        log.info("email dispatched to {} subject='{}'", LogSanitizer.maskEmail(message.to()), message.subject());
    }

    private String from() {
        String name = props.getFromName();
        return name != null && !name.isBlank()
                ? name + " <" + props.getFromAddress() + ">"
                : props.getFromAddress();
    }
}
