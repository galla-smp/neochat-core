package dev.gallasmp.chatcore;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SpamTrackerTest {
    @Test
    void detectsRepeatedMessagesAfterConfiguredCount() {
        SpamTracker tracker = new SpamTracker();

        assertFalse(tracker.isSpam("hello", 1_000, 10_000, 5, 15_000, 3));
        assertFalse(tracker.isSpam("hello", 2_000, 10_000, 5, 15_000, 3));
        assertTrue(tracker.isSpam("hello", 3_000, 10_000, 5, 15_000, 3));
    }

    @Test
    void detectsMessageBurstsWithinTheConfiguredWindow() {
        SpamTracker tracker = new SpamTracker();

        assertFalse(tracker.isSpam("one", 1_000, 10_000, 2, 15_000, 10));
        assertFalse(tracker.isSpam("two", 2_000, 10_000, 2, 15_000, 10));
        assertTrue(tracker.isSpam("three", 3_000, 10_000, 2, 15_000, 10));
    }
}
