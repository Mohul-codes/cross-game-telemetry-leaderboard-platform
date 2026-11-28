package com.telemetry.match.error;

import java.util.List;

public class UnknownPlayersException extends RuntimeException {
    private final List<String> missingPlayerIds;

    public UnknownPlayersException(List<String> missingPlayerIds) {
        super("One or more player IDs do not exist");
        this.missingPlayerIds = List.copyOf(missingPlayerIds);
    }

    public List<String> missingPlayerIds() {
        return missingPlayerIds;
    }
}
