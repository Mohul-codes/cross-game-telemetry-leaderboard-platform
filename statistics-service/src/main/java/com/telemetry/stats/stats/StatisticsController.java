package com.telemetry.stats.stats;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/stats")
public class StatisticsController {

    private final PlayerGameStatsRepository repository;

    public StatisticsController(PlayerGameStatsRepository repository) {
        this.repository = repository;
    }

    @GetMapping("/{playerId}")
    public List<PlayerGameStatsResponse> getPlayerStats(@PathVariable UUID playerId) {
        return repository.findByIdPlayerIdOrderByIdGameIdAsc(playerId).stream()
                .map(PlayerGameStatsResponse::from)
                .toList();
    }

    @GetMapping("/{playerId}/games/{gameId}")
    public ResponseEntity<?> getPlayerGameStats(@PathVariable UUID playerId, @PathVariable String gameId) {
        return repository.findByIdPlayerIdAndIdGameId(playerId, gameId)
                .<ResponseEntity<?>>map(entity -> ResponseEntity.ok(PlayerGameStatsResponse.from(entity)))
                .orElseGet(() -> {
                    ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                            HttpStatus.NOT_FOUND, "No statistics found for player " + playerId + " in game " + gameId);
                    problem.setTitle("Statistics Not Found");
                    problem.setType(URI.create("https://telemetry.platform/errors/not-found"));
                    return ResponseEntity.status(HttpStatus.NOT_FOUND)
                            .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                            .body(problem);
                });
    }
}
