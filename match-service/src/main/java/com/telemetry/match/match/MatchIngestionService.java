package com.telemetry.match.match;

import com.telemetry.match.error.MatchValidationException;
import com.telemetry.match.grpc.PlayerGrpcClient;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
public class MatchIngestionService {

    private static final Logger log = LoggerFactory.getLogger(MatchIngestionService.class);

    private final MatchRepository matchRepository;
    private final MatchPersistenceService persistenceService;
    private final PlayerGrpcClient playerGrpcClient;
    private final MeterRegistry meterRegistry;
    private final Tracer tracer;

    public MatchIngestionService(
            MatchRepository matchRepository,
            MatchPersistenceService persistenceService,
            PlayerGrpcClient playerGrpcClient,
            MeterRegistry meterRegistry,
            ObjectProvider<Tracer> tracerProvider) {
        this.matchRepository = matchRepository;
        this.persistenceService = persistenceService;
        this.playerGrpcClient = playerGrpcClient;
        this.meterRegistry = meterRegistry;
        this.tracer = tracerProvider.getIfAvailable();
    }

    public IngestionResult completeMatch(CompleteMatchRequest request, String incomingTraceparent) {
        validateUniqueParticipants(request.participants());

        Optional<MatchEntity> existing = matchRepository.findByExternalMatchId(request.externalMatchId());
        if (existing.isPresent()) {
            log.info("Idempotent replay detected externalMatchId={} matchId={}",
                    request.externalMatchId(), existing.get().getId());
            return new IngestionResult(toResponse(existing.get(), true), false);
        }

        List<UUID> playerIds = request.participants().stream().map(ParticipantRequest::playerId).toList();
        playerGrpcClient.validatePlayersExist(playerIds);

        String traceparent = resolveTraceparent(incomingTraceparent);
        try {
            MatchEntity created = persistenceService.persistMatchAndOutbox(request, traceparent);
            meterRegistry.counter("telemetry.matches.ingested", "gameId", created.getGameId()).increment();
            log.info("Ingested matchId={} externalMatchId={} gameId={} participants={}",
                    created.getId(), created.getExternalMatchId(), created.getGameId(), created.getParticipants().size());
            return new IngestionResult(toResponse(created, false), true);
        } catch (DataIntegrityViolationException race) {
            MatchEntity raced = matchRepository.findByExternalMatchId(request.externalMatchId())
                    .orElseThrow(() -> race);
            log.info("Resolved concurrent duplicate externalMatchId={} matchId={}",
                    request.externalMatchId(), raced.getId());
            return new IngestionResult(toResponse(raced, true), false);
        }
    }

    private void validateUniqueParticipants(List<ParticipantRequest> participants) {
        Set<UUID> seen = new HashSet<>();
        for (ParticipantRequest participant : participants) {
            if (!seen.add(participant.playerId())) {
                throw new MatchValidationException("Duplicate playerId in participants: " + participant.playerId());
            }
        }
    }

    private String resolveTraceparent(String incomingTraceparent) {
        if (tracer != null) {
            Span span = tracer.currentSpan();
            if (span != null && span.context() != null) {
                String traceId = span.context().traceId();
                String spanId = span.context().spanId();
                if (traceId != null && spanId != null) {
                    return "00-" + traceId + "-" + spanId + "-01";
                }
            }
        }
        return incomingTraceparent;
    }

    private MatchResponse toResponse(MatchEntity entity, boolean duplicate) {
        return new MatchResponse(
                entity.getId(),
                entity.getExternalMatchId(),
                entity.getGameId(),
                entity.getRegion(),
                entity.getSeasonId(),
                entity.getCompletedAt(),
                entity.getParticipants().size(),
                duplicate
        );
    }

    public record IngestionResult(MatchResponse response, boolean created) {
    }
}
