package com.telemetry.match.match;

import com.telemetry.match.error.MatchValidationException;
import com.telemetry.match.error.UnknownPlayersException;
import com.telemetry.match.grpc.PlayerGrpcClient;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.tracing.Tracer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MatchIngestionServiceTest {

    @Mock
    private MatchRepository matchRepository;
    @Mock
    private MatchPersistenceService persistenceService;
    @Mock
    private PlayerGrpcClient playerGrpcClient;
    @Mock
    private ObjectProvider<Tracer> tracerProvider;

    private SimpleMeterRegistry meterRegistry;
    private MatchIngestionService service;

    @BeforeEach
    void setUp() {
        meterRegistry = new SimpleMeterRegistry();
        when(tracerProvider.getIfAvailable()).thenReturn(null);
        service = new MatchIngestionService(matchRepository, persistenceService, playerGrpcClient, meterRegistry, tracerProvider);
    }

    @Test
    void rejectsDuplicateParticipantPlayerIds() {
        UUID dup = UUID.randomUUID();
        CompleteMatchRequest req = new CompleteMatchRequest(
                "valorant", "NA", "2026-S1", "ext-dup", Instant.now(),
                List.of(
                        new ParticipantRequest(dup, 10, 5, 2, 100, true),
                        new ParticipantRequest(dup, 8, 4, 1, 50, true)
                )
        );

        assertThatThrownBy(() -> service.completeMatch(req, null))
                .isInstanceOf(MatchValidationException.class)
                .hasMessageContaining("Duplicate playerId");
        verifyNoInteractions(playerGrpcClient, persistenceService);
    }

    @Test
    void returnsExistingMatchWithCreatedFalseOnIdempotentReplay() {
        UUID matchId = UUID.randomUUID();
        UUID playerId = UUID.randomUUID();
        MatchEntity existing = new MatchEntity(matchId, "ext-001", "valorant", "NA", "2026-S1", Instant.now(), Instant.now());
        when(matchRepository.findByExternalMatchId("ext-001")).thenReturn(Optional.of(existing));

        CompleteMatchRequest req = new CompleteMatchRequest(
                "valorant", "NA", "2026-S1", "ext-001", Instant.now(),
                List.of(new ParticipantRequest(playerId, 12, 3, 4, 250, true))
        );

        MatchIngestionService.IngestionResult result = service.completeMatch(req, null);
        assertThat(result.created()).isFalse();
        assertThat(result.response().duplicate()).isTrue();
        assertThat(result.response().matchId()).isEqualTo(matchId);
        verifyNoInteractions(playerGrpcClient, persistenceService);
    }

    @Test
    void handlesConcurrentUniqueConstraintRaceCleanly() {
        UUID matchId = UUID.randomUUID();
        UUID playerId = UUID.randomUUID();
        MatchEntity racedEntity = new MatchEntity(matchId, "ext-race", "apex", "EU", "2026-S1", Instant.now(), Instant.now());

        when(matchRepository.findByExternalMatchId("ext-race"))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(racedEntity));
        doNothing().when(playerGrpcClient).validatePlayersExist(anyCollection());
        when(persistenceService.persistMatchAndOutbox(any(), any()))
                .thenThrow(new DataIntegrityViolationException("duplicate key uq_matches_external_match_id"));

        CompleteMatchRequest req = new CompleteMatchRequest(
                "apex", "EU", "2026-S1", "ext-race", Instant.now(),
                List.of(new ParticipantRequest(playerId, 7, 2, 3, 180, true))
        );

        MatchIngestionService.IngestionResult result = service.completeMatch(req, null);
        assertThat(result.created()).isFalse();
        assertThat(result.response().matchId()).isEqualTo(matchId);
        assertThat(result.response().duplicate()).isTrue();
    }

    @Test
    void propagatesUnknownPlayersFor422Handling() {
        UUID missing = UUID.randomUUID();
        when(matchRepository.findByExternalMatchId("ext-missing")).thenReturn(Optional.empty());
        doThrow(new UnknownPlayersException(List.of(missing.toString())))
                .when(playerGrpcClient).validatePlayersExist(anyCollection());

        CompleteMatchRequest req = new CompleteMatchRequest(
                "fifa", "APAC", "2026-S1", "ext-missing", Instant.now(),
                List.of(new ParticipantRequest(missing, 3, 1, 2, 90, true))
        );

        assertThatThrownBy(() -> service.completeMatch(req, null))
                .isInstanceOf(UnknownPlayersException.class)
                .satisfies(ex -> assertThat(((UnknownPlayersException) ex).missingPlayerIds())
                        .containsExactly(missing.toString()));
    }
}
