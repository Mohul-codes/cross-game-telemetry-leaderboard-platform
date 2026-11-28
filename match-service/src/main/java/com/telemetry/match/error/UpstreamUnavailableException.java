package com.telemetry.match.error;

public class UpstreamUnavailableException extends RuntimeException {
    private final int retryAfterSeconds;

    public UpstreamUnavailableException(String message, int retryAfterSeconds, Throwable cause) {
        super(message, cause);
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public int retryAfterSeconds() {
        return retryAfterSeconds;
    }
}
