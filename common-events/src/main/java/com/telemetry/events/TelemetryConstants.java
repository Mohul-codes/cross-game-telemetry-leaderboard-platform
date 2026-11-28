package com.telemetry.events;

import java.util.Set;

/**
 * Frozen region, game, topic, and header constants shared across all services.
 */
public final class TelemetryConstants {

    public static final String TOPIC_MATCH_COMPLETED_V1 = "match.completed.v1";
    public static final String TOPIC_MATCH_COMPLETED_V1_DLT = "match.completed.v1.dlt";
    public static final String DLT_SUFFIX = ".dlt";

    public static final String HEADER_EVENT_ID = "event-id";
    public static final String HEADER_SCHEMA_VERSION = "schema-version";
    public static final String HEADER_TRACEPARENT = "traceparent";
    public static final String HEADER_PLAYER_ID = "X-Player-Id";
    public static final String HEADER_PLAYER_REGION = "X-Player-Region";
    public static final String HEADER_API_KEY = "X-Api-Key";

    public static final Set<String> VALID_REGIONS = Set.of("APAC", "EU", "NA");
    public static final Set<String> KNOWN_GAMES = Set.of("valorant", "apex", "fifa");

    private TelemetryConstants() {
    }

    public static boolean isValidRegion(String region) {
        return region != null && VALID_REGIONS.contains(region);
    }
}
