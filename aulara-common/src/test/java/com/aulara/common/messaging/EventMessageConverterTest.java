package com.aulara.common.messaging;

import com.aulara.common.event.AttendanceMarkedEvent;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * M12 (stage 1): the shared event converter is a tolerant reader — a message carrying a field the
 * consumer's record does not know is still deserialized, so a producer can add a field without breaking
 * older consumers. Spring's default converter happens to be lenient today too; routing every service
 * through this factory makes that tolerance explicit and guards it against a future framework-default
 * change — this test fails if the property ever silently flips back.
 */
class EventMessageConverterTest {

    private static final String WITH_UNKNOWN_FIELD =
            "{\"sessionId\":10,\"studentId\":20,\"recipientIds\":[30],\"status\":\"PRESENT\","
                    + "\"futureFieldAddedByANewerProducer\":\"ignored\"}";

    private static Message message() {
        MessageProperties props = new MessageProperties();
        props.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        props.setHeader("__TypeId__", AttendanceMarkedEvent.class.getName());
        return new Message(WITH_UNKNOWN_FIELD.getBytes(StandardCharsets.UTF_8), props);
    }

    @Test
    void tolerantConverterIgnoresUnknownFutureFields() {
        Object result = EventMessageConverter.tolerant().fromMessage(message());
        assertThat(result).isInstanceOf(AttendanceMarkedEvent.class);
        AttendanceMarkedEvent event = (AttendanceMarkedEvent) result;
        assertThat(event.sessionId()).isEqualTo(10L);
        assertThat(event.status()).isEqualTo("PRESENT");
    }
}
