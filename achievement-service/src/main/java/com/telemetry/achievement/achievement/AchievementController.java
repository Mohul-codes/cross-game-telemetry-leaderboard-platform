package com.telemetry.achievement.achievement;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/achievements")
public class AchievementController {

    private final AchievementProcessor processor;

    public AchievementController(AchievementProcessor processor) {
        this.processor = processor;
    }

    @GetMapping("/{playerId}")
    public PlayerAchievementsResponse getPlayerAchievements(@PathVariable UUID playerId) {
        return processor.getPlayerAchievements(playerId);
    }
}
