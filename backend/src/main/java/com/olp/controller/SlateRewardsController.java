package com.olp.controller;

import com.olp.dto.SlateRewardsResponse;
import com.olp.security.ChildPrincipal;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.sql.Timestamp;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.stream.Collectors;

/** Private streak and sticker progress for the child studio. Never compared with other children. */
@RestController
@RequestMapping("/api/slate")
public class SlateRewardsController {

    private final JdbcTemplate jdbcTemplate;

    public SlateRewardsController(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** {@code tz} is the device's time zone, so a day ends at the child's midnight, not the server's. */
    @GetMapping("/rewards")
    public SlateRewardsResponse rewards(@AuthenticationPrincipal ChildPrincipal learner,
                                        @RequestParam(required = false) String tz) {
        if (learner == null) {
            throw new AccessDeniedException("A child learning session is required");
        }
        ZoneId zone = zoneOrUtc(tz);
        Set<LocalDate> days = jdbcTemplate.queryForList(
                        "SELECT DISTINCT date_trunc('minute', created_at) FROM mastery_snapshots WHERE child_profile_id = ?",
                        Timestamp.class, learner.childProfileId()).stream()
                .map(t -> t.toInstant().atZone(zone).toLocalDate())
                .collect(Collectors.toSet());
        return new SlateRewardsResponse(currentStreak(days, LocalDate.now(zone)), days.size());
    }

    /** Days in a row up to today. Yesterday still counts, since today's practice may be yet to come. */
    static int currentStreak(Set<LocalDate> days, LocalDate today) {
        LocalDate day = days.contains(today) ? today : today.minusDays(1);
        int streak = 0;
        while (days.contains(day)) {
            streak++;
            day = day.minusDays(1);
        }
        return streak;
    }

    private static ZoneId zoneOrUtc(String tz) {
        try {
            return tz == null || tz.isBlank() ? ZoneOffset.UTC : ZoneId.of(tz);
        } catch (DateTimeException e) {
            return ZoneOffset.UTC;
        }
    }
}
