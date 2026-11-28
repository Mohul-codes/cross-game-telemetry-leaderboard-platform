package com.telemetry.match.match;

import com.telemetry.events.EventIdGenerator;
import com.telemetry.events.MatchCompletedEvent;
import com.telemetry.events.PlayerMatchResult;
import com.telemetry.events.TelemetryConstants;
import com.telemetry.match.outbox.OutboxEntity;
import com.telemetry.match.outbox.OutboxRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Executes the atomic PostgreSQL transaction persisting the match, its participants,
 * and the transactional outbox event row together. Never performs a Kafka dual-write.
 */
@Service
public class MatchPersistenceService {

    private final MatchRepository matchRepository;
    private final OutboxRepository outboxRepository;
    private final ObjectMapper objectMapper;

    public MatchPersistenceService(
            MatchRepository matchRepository,
            OutboxRepository outboxRepository,
            ObjectMapper objectMapper) {
        this.matchRepository = matchRepository;
        this.outboxRepository = outboxRepository;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public MatchEntity persistMatchAndOutbox(CompleteMatchRequest request, String traceparent) {
        UUID matchId = UUID.randomUUID();
        Instant now = Instant.now();

        MatchEntity match = new MatchEntity(
                matchId,
                request.externalMatchId(),
                request.gameId(),
                request.region(),
                request.seasonId(),
                request.completedAt(),
                now
        );

        for (ParticipantRequest p : request.participants()) {
            match.addParticipant(new MatchParticipantEntity(
                    match,
                    new MatchParticipantId(matchId, p.playerId()),
                    p.kills(),
                    p.deaths(),
                    p.assists(),
                    p.scoreDelta(),
                    p.won()
            ));
        }

        matchRepository.saveAndFlush(match);

        UUID eventId = EventIdGenerator.forMatchCompleted(matchId);
        List<PlayerMatchResult> results = request.participants().stream()
                .map(p -> new PlayerMatchResult(p.playerId(), p.kills(), p.deaths(), p.assists(), p.scoreDelta(), p.won()))
                .toList();

        MatchCompletedEvent event = new MatchCompletedEvent(
                eventId,
                matchId,
                request.externalMatchId(),
                request.gameId(),
                request.region(),
                request.seasonId(),
                request.completedAt(),
                MatchCompletedEvent.CURRENT_SCHEMA_VERSION,
                results
        );

        Map<String, String> headers = new LinkedHashMap<>();
        headers.put(TelemetryConstants.HEADER_EVENT_ID, eventId.toString());
        headers.put(TelemetryConstants.HEADER_SCHEMA_VERSION, MatchCompletedEvent.CURRENT_SCHEMA_VERSION);
        if (traceparent != null && !traceparent.isBlank()) {
            headers.put(TelemetryConstants.HEADER_TRACEPARENT, traceparent);
        }

        String payloadJson = objectMapper.writeValueAsString(event);
        String headersJson = objectMapper.writeValueAsString(headers);

        outboxRepository.save(new OutboxEntity(
                matchId,
                TelemetryConstants.TOPIC_MATCH_COMPLETED_V1,
                matchId.toString(),
                payloadJson,
                headersJson,
                now
        ));

        return match;
    }
}
