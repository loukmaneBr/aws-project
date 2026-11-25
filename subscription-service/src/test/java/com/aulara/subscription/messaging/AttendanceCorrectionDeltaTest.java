package com.aulara.subscription.messaging;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The pack-delta rule, exhaustively and then structurally.
 *
 * <p>A wrong delta silently creates or destroys paid-for sessions, so this is checked two ways: every
 * status pair explicitly (the matrix the plan asks for), and the telescoping property that makes long
 * correction chains safe — correcting A→B→C must cost exactly what correcting A→C would.
 */
class AttendanceCorrectionDeltaTest {

    private static final List<String> STATUSES = List.of("PRESENT", "ABSENT", "LATE");

    @Test
    void onlyPresentConsumesSoTheMatrixIsPlusOneMinusOneOrZero() {
        // Deductions: a non-consuming mark becomes PRESENT.
        assertThat(AttendanceCorrectionConsumer.deltaOf("ABSENT", "PRESENT")).isEqualTo(1);
        assertThat(AttendanceCorrectionConsumer.deltaOf("LATE", "PRESENT")).isEqualTo(1);

        // Refunds: a PRESENT that should not have been.
        assertThat(AttendanceCorrectionConsumer.deltaOf("PRESENT", "ABSENT")).isEqualTo(-1);
        assertThat(AttendanceCorrectionConsumer.deltaOf("PRESENT", "LATE")).isEqualTo(-1);

        // Neither status consumes, so the pack is untouched.
        assertThat(AttendanceCorrectionConsumer.deltaOf("ABSENT", "LATE")).isZero();
        assertThat(AttendanceCorrectionConsumer.deltaOf("LATE", "ABSENT")).isZero();

        // Same-status corrections are rejected upstream, but must be free if they ever arrive.
        for (String status : STATUSES) {
            assertThat(AttendanceCorrectionConsumer.deltaOf(status, status)).isZero();
        }
    }

    @Test
    void correctingFromAnUnmarkedRecordCostsOnlyWhatTheNewStatusConsumes() {
        assertThat(AttendanceCorrectionConsumer.deltaOf(null, "PRESENT")).isEqualTo(1);
        assertThat(AttendanceCorrectionConsumer.deltaOf(null, "ABSENT")).isZero();
        assertThat(AttendanceCorrectionConsumer.deltaOf(null, "LATE")).isZero();
    }

    @Test
    void aChainOfCorrectionsCostsExactlyWhatItsEndpointsCost() {
        // The invariant that keeps balances honest under repeated correction: the deltas telescope, so
        // the balance only ever depends on the FIRST and the EFFECTIVE (last) status — never on the
        // path taken, however many times an admin changed their mind.
        Random random = new Random(20260806L);
        for (int trial = 0; trial < 500; trial++) {
            String first = STATUSES.get(random.nextInt(STATUSES.size()));
            String current = first;
            int applied = 0;

            int corrections = 1 + random.nextInt(6);
            for (int i = 0; i < corrections; i++) {
                String next = STATUSES.get(random.nextInt(STATUSES.size()));
                applied += AttendanceCorrectionConsumer.deltaOf(current, next);
                current = next;
            }

            assertThat(applied)
                    .as("chain %s -> ... -> %s must cost the same as the direct correction", first, current)
                    .isEqualTo(AttendanceCorrectionConsumer.deltaOf(first, current));
        }
    }
}
