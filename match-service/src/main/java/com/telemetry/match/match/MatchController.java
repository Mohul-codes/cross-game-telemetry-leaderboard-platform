package com.telemetry.match.match;

import com.telemetry.events.TelemetryConstants;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/matches")
public class MatchController {

    private final MatchIngestionService ingestionService;
    private final MatchRepository matchRepository;

    public MatchController(MatchIngestionService ingestionService, MatchRepository matchRepository) {
        this.ingestionService = ingestionService;
        this.matchRepository = matchRepository;
    }

    @PostMapping("/complete")
    public ResponseEntity<MatchResponse> completeMatch(
            @Valid @RequestBody CompleteMatchRequest request,
            @RequestHeader(name = TelemetryConstants.HEADER_TRACEPARENT, required = false) String traceparent) {
        MatchIngestionService.IngestionResult result = ingestionService.completeMatch(request, traceparent);
        HttpStatus status = result.created() ? HttpStatus.CREATED : HttpStatus.OK;
        return ResponseEntity.status(status).body(result.response());
    }

    @GetMapping("/{id}")
    public ResponseEntity<MatchResponse> getMatch(@PathVariable UUID id) {
        return matchRepository.findById(id)
                .map(entity -> ResponseEntity.ok(new MatchResponse(
                        entity.getId(),
                        entity.getExternalMatchId(),
                        entity.getGameId(),
                        entity.getRegion(),
                        entity.getSeasonId(),
                        entity.getCompletedAt(),
                        entity.getParticipants().size(),
                        false
                )))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }
}
