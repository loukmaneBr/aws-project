package com.aulara.session.messaging;

import com.aulara.common.event.AttendanceCorrectedEvent;
import com.aulara.common.event.AttendanceMarkedEvent;
import com.aulara.common.event.ChangeRequestDecidedEvent;
import com.aulara.common.event.SessionCancelledEvent;
import com.aulara.common.event.SessionCreatedEvent;
import com.aulara.common.event.SessionRescheduledEvent;
import com.aulara.common.event.TeacherSubstitutedEvent;
import com.aulara.common.messaging.EventChannels;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

/** Every publish is logged — no session state change is silent (blueprint §8.4). */
@Component
public class SessionEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(SessionEventPublisher.class);

    private final RabbitTemplate rabbit;

    public SessionEventPublisher(RabbitTemplate rabbit) {
        this.rabbit = rabbit;
    }

    public void publishCreated(SessionCreatedEvent event) {
        log.info("publishing {} -> {}", EventChannels.RK_SESSION_CREATED, event);
        rabbit.convertAndSend(EventChannels.EXCHANGE, EventChannels.RK_SESSION_CREATED, event);
    }

    public void publishCancelled(SessionCancelledEvent event) {
        log.info("publishing {} -> {}", EventChannels.RK_SESSION_CANCELLED, event);
        rabbit.convertAndSend(EventChannels.EXCHANGE, EventChannels.RK_SESSION_CANCELLED, event);
    }

    public void publishRescheduled(SessionRescheduledEvent event) {
        log.info("publishing {} -> {}", EventChannels.RK_SESSION_RESCHEDULED, event);
        rabbit.convertAndSend(EventChannels.EXCHANGE, EventChannels.RK_SESSION_RESCHEDULED, event);
    }

    public void publishSubstituted(TeacherSubstitutedEvent event) {
        log.info("publishing {} -> {}", EventChannels.RK_TEACHER_SUBSTITUTED, event);
        rabbit.convertAndSend(EventChannels.EXCHANGE, EventChannels.RK_TEACHER_SUBSTITUTED, event);
    }

    public void publishAttendanceMarked(AttendanceMarkedEvent event) {
        log.info("publishing {} -> {}", EventChannels.RK_ATTENDANCE_MARKED, event);
        rabbit.convertAndSend(EventChannels.EXCHANGE, EventChannels.RK_ATTENDANCE_MARKED, event);
    }

    public void publishAttendanceCorrected(AttendanceCorrectedEvent event) {
        log.info("publishing {} -> {}", EventChannels.RK_ATTENDANCE_CORRECTED, event);
        rabbit.convertAndSend(EventChannels.EXCHANGE, EventChannels.RK_ATTENDANCE_CORRECTED, event);
    }

    public void publishChangeRequestDecided(ChangeRequestDecidedEvent event) {
        log.info("publishing {} -> {}", EventChannels.RK_CHANGE_REQUEST_DECIDED, event);
        rabbit.convertAndSend(EventChannels.EXCHANGE, EventChannels.RK_CHANGE_REQUEST_DECIDED, event);
    }
}
