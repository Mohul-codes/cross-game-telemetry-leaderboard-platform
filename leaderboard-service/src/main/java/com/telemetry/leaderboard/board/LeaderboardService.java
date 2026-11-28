package com.telemetry.leaderboard.board;

import com.telemetry.events.MatchCompletedEvent;
import com.telemetry.events.PlayerMatchResult;
import com.telemetry.leaderboard.grpc.PlayerFriendGrpcClient;
import com.telemetry.leaderboard.score.CompositeScoreEncoder;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class LeaderboardService {

    private static final Logger log = LoggerFactory.getLogger(LeaderboardService.class);
    public static final int DEFAULT_TOP = 50;
    public static final int MAX_TOP = 100;
    public static final int DEFAULT_NEIGHBOURS = 5;

    private final StringRedisTemplate redisTemplate;
    private final PlayerFriendGrpcClient friendGrpcClient;
    private final MeterRegistry meterRegistry;
    private final DefaultRedisScript<Long> updateScript;
    private final long dedupTtlSeconds;

    public LeaderboardService(
            StringRedisTemplate redisTemplate,
            PlayerFriendGrpcClient friendGrpcClient,
            MeterRegistry meterRegistry,
            @Value("${telemetry.leaderboard.dedup-ttl-seconds:604800}") long dedupTtlSeconds) {
        this.redisTemplate = redisTemplate;
        this.friendGrpcClient = friendGrpcClient;
        this.meterRegistry = meterRegistry;
        this.dedupTtlSeconds = dedupTtlSeconds;
        this.updateScript = new DefaultRedisScript<>();
        this.updateScript.setLocation(new ClassPathResource("redis/update_leaderboard.lua"));
        this.updateScript.setResultType(Long.class);
    }

    /**
     * Atomically deduplicates {@code eventId} and updates global, regional, and seasonal sorted sets
     * inside a single Redis Lua script invocation.
     */
    public boolean applyMatchCompleted(MatchCompletedEvent event) {
        long secondsSince2026 = CompositeScoreEncoder.secondsSinceEpoch2026(event.completedAt());
        List<String> keys = List.of(
                LeaderboardKeys.processedEvent(event.eventId().toString()),
                LeaderboardKeys.global(event.gameId()),
                LeaderboardKeys.region(event.gameId(), event.region()),
                LeaderboardKeys.season(event.gameId(), event.seasonId())
        );

        List<String> args = new ArrayList<>(3 + event.players().size() * 2);
        args.add(String.valueOf(dedupTtlSeconds));
        args.add(String.valueOf(secondsSince2026));
        args.add(String.valueOf(event.players().size()));
        for (PlayerMatchResult p : event.players()) {
            args.add(p.playerId().toString());
            args.add(String.valueOf(p.scoreDelta()));
        }

        Long result = redisTemplate.execute(updateScript, keys, args.toArray());
        if (result == null || result == 0L) {
            meterRegistry.counter("telemetry.kafka.duplicates.skipped", "service", "leaderboard-service").increment();
            log.info("Skipped duplicate leaderboard eventId={} matchId={}", event.eventId(), event.matchId());
            return false;
        }
        log.info("Applied leaderboard update matchId={} eventId={} gameId={} players={}",
                event.matchId(), event.eventId(), event.gameId(), event.players().size());
        return true;
    }

    public List<LeaderboardEntryDto> getTop(String redisKey, String boardTypeTag, int requestedLimit) {
        int limit = clampLimit(requestedLimit);
        Timer.Sample sample = Timer.start(meterRegistry);
        try {
            Set<ZSetOperations.TypedTuple<String>> tuples =
                    redisTemplate.opsForZSet().reverseRangeWithScores(redisKey, 0, limit - 1L);
            return mapTuplesToEntries(tuples, 1L);
        } finally {
            sample.stop(meterRegistry.timer("leaderboard.query.latency", "boardType", boardTypeTag));
        }
    }

    public PlayerRankResponse getPlayerRank(String gameId, String boardTypeTag, String scopeKey,
                                            String redisKey, String playerId, int neighbourRadius) {
        int radius = Math.max(0, Math.min(neighbourRadius, 25));
        Timer.Sample sample = Timer.start(meterRegistry);
        try {
            Long zeroBasedRank = redisTemplate.opsForZSet().reverseRank(redisKey, playerId);
            if (zeroBasedRank == null) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Player " + playerId + " not ranked on " + redisKey);
            }
            Double rawScore = redisTemplate.opsForZSet().score(redisKey, playerId);
            Long total = redisTemplate.opsForZSet().zCard(redisKey);

            long start = Math.max(0L, zeroBasedRank - radius);
            long end = zeroBasedRank + radius;
            Set<ZSetOperations.TypedTuple<String>> window =
                    redisTemplate.opsForZSet().reverseRangeWithScores(redisKey, start, end);
            List<LeaderboardEntryDto> neighbours = mapTuplesToEntries(window, start + 1L);

            return new PlayerRankResponse(
                    gameId,
                    boardTypeTag,
                    scopeKey,
                    playerId,
                    zeroBasedRank + 1L,
                    rawScore == null ? 0L : CompositeScoreEncoder.decodePoints(rawScore),
                    total == null ? 0L : total,
                    neighbours
            );
        } finally {
            sample.stop(meterRegistry.timer("leaderboard.query.latency", "boardType", boardTypeTag));
        }
    }

    /**
     * Queries accepted friend IDs over gRPC (500ms deadline), executes ONE {@code ZMSCORE} against
     * {@code lb:{gameId}:global} including the caller, and sorts in memory without creating temporary keys.
     */
    public List<LeaderboardEntryDto> getFriendsLeaderboard(String gameId, UUID playerId) {
        Timer.Sample sample = Timer.start(meterRegistry);
        try {
            List<String> friendIds = friendGrpcClient.getAcceptedFriendIds(playerId);
            LinkedHashSet<String> memberSet = new LinkedHashSet<>();
            memberSet.add(playerId.toString());
            memberSet.addAll(friendIds);
            List<String> members = new ArrayList<>(memberSet);

            String globalKey = LeaderboardKeys.global(gameId);
            List<Double> scores = redisTemplate.opsForZSet().score(globalKey, members.toArray());

            record ScoredMember(String playerId, double compositeScore, long points) { }
            List<ScoredMember> scored = new ArrayList<>(members.size());
            for (int i = 0; i < members.size(); i++) {
                Double s = (scores != null && i < scores.size()) ? scores.get(i) : null;
                if (s != null) {
                    scored.add(new ScoredMember(members.get(i), s, CompositeScoreEncoder.decodePoints(s)));
                } else {
                    scored.add(new ScoredMember(members.get(i), -1.0, 0L));
                }
            }

            scored.sort(Comparator.comparingDouble(ScoredMember::compositeScore).reversed()
                    .thenComparing(ScoredMember::playerId));

            List<LeaderboardEntryDto> result = new ArrayList<>(scored.size());
            for (int i = 0; i < scored.size(); i++) {
                ScoredMember m = scored.get(i);
                result.add(new LeaderboardEntryDto(i + 1L, m.playerId(), m.points()));
            }
            return result;
        } finally {
            sample.stop(meterRegistry.timer("leaderboard.query.latency", "boardType", "FRIENDS"));
        }
    }

    private List<LeaderboardEntryDto> mapTuplesToEntries(Set<ZSetOperations.TypedTuple<String>> tuples, long startRank) {
        if (tuples == null || tuples.isEmpty()) {
            return List.of();
        }
        List<LeaderboardEntryDto> entries = new ArrayList<>(tuples.size());
        long rank = startRank;
        for (ZSetOperations.TypedTuple<String> tuple : tuples) {
            if (tuple.getValue() != null && tuple.getScore() != null) {
                entries.add(new LeaderboardEntryDto(
                        rank++,
                        tuple.getValue(),
                        CompositeScoreEncoder.decodePoints(tuple.getScore())
                ));
            }
        }
        return entries;
    }

    private static int clampLimit(int requestedLimit) {
        if (requestedLimit <= 0) {
            return DEFAULT_TOP;
        }
        return Math.min(requestedLimit, MAX_TOP);
    }
}
