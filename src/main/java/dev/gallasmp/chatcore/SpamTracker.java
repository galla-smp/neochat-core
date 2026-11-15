package dev.gallasmp.chatcore;

import java.util.ArrayDeque;
import java.util.Locale;

final class SpamTracker {
    private final ArrayDeque<Long> messageTimes = new ArrayDeque<>();
    private String previousMessage;
    private long previousMessageAt;
    private int duplicateCount;

    synchronized boolean isSpam(String message, long now, long windowMillis, int maxMessages,
            long duplicateWindowMillis, int duplicateThreshold) {
        while (!messageTimes.isEmpty() && now - messageTimes.peekFirst() > windowMillis) {
            messageTimes.removeFirst();
        }
        messageTimes.addLast(now);
        boolean burst = messageTimes.size() > maxMessages;

        String normalized = message.strip().toLowerCase(Locale.ROOT);
        if (!normalized.isEmpty() && normalized.equals(previousMessage)
                && now - previousMessageAt <= duplicateWindowMillis) {
            duplicateCount++;
        } else {
            duplicateCount = 1;
        }
        previousMessage = normalized;
        previousMessageAt = now;

        boolean repeated = duplicateCount >= duplicateThreshold;
        if (repeated) {
            duplicateCount = 1;
        }
        return burst || repeated;
    }
}
