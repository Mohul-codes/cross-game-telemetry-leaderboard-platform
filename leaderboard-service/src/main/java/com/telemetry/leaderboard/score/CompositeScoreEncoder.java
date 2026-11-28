package com.telemetry.leaderboard.score;

import java.time.Instant;

/**
 * Exact 53-bit integer composite score encoder for Redis Sorted Sets (IEEE-754 doubles):
 * <pre>
 *   score = points * 2^27 + (2^27 - 1 - secondsSinceEpoch2026)
 * </pre>
 * <ul>
 *   <li>Points range: {@code 0 <= points <= 2^26 - 1} (67,108,863) so the composite integer stays strictly within 53 exact significand bits.</li>
 *   <li>Timestamp window: {@code 0 <= secondsSinceEpoch2026 <= 2^27 - 1} (~4.25 years starting {@code 2026-01-01T00:00:00Z} through {@code 2030-04-03}).</li>
 *   <li>Ordering: higher points always rank higher; equal points rank by earlier achievement timestamp.</li>
 * </ul>
 */
public final class CompositeScoreEncoder {

    public static final Instant EPOCH_2026 = Instant.parse("2026-01-01T00:00:00Z");
    public static final long SHIFT = 1L << 27;            // 134,217,728
    public static final long MAX_TIME_BITS = SHIFT - 1L;  // 134,217,727 (~4.25 years)
    public static final long MAX_POINTS = (1L << 26) - 1L; // 67,108,863 (keeps score < 2^53)

    private CompositeScoreEncoder() {
    }

    public static long secondsSinceEpoch2026(Instant timestamp) {
        if (timestamp == null) {
            throw new IllegalArgumentException("timestamp must not be null");
        }
        long seconds = timestamp.getEpochSecond() - EPOCH_2026.getEpochSecond();
        if (seconds < 0 || seconds > MAX_TIME_BITS) {
            throw new IllegalArgumentException(
                    "timestamp " + timestamp + " is outside supported 2026-2030 epoch window [0, " + MAX_TIME_BITS + "]");
        }
        return seconds;
    }

    public static double encode(long points, Instant achievedAt) {
        return encode(points, secondsSinceEpoch2026(achievedAt));
    }

    public static double encode(long points, long secondsSinceEpoch2026) {
        if (points < 0 || points > MAX_POINTS) {
            throw new IllegalArgumentException("points must be in [0, " + MAX_POINTS + "], got " + points);
        }
        if (secondsSinceEpoch2026 < 0 || secondsSinceEpoch2026 > MAX_TIME_BITS) {
            throw new IllegalArgumentException("secondsSinceEpoch2026 out of bounds: " + secondsSinceEpoch2026);
        }
        long composite = (points * SHIFT) + (MAX_TIME_BITS - secondsSinceEpoch2026);
        return (double) composite;
    }

    public static long decodePoints(double score) {
        if (Double.isNaN(score) || Double.isInfinite(score) || score < 0) {
            throw new IllegalArgumentException("Invalid composite score: " + score);
        }
        return (long) Math.floor(score / (double) SHIFT);
    }

    public static Instant decodeAchievedAt(double score) {
        long composite = (long) score;
        long invertedTime = composite % SHIFT;
        long secondsSince2026 = MAX_TIME_BITS - invertedTime;
        return EPOCH_2026.plusSeconds(secondsSince2026);
    }
}
