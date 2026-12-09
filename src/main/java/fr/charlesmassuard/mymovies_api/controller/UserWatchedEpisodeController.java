package fr.charlesmassuard.mymovies_api.controller;

import fr.charlesmassuard.mymovies_api.exceptions.UserException;
import fr.charlesmassuard.mymovies_api.service.UserWatchedEpisodeService;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/user/series/{serieId}/episodes")
@RequiredArgsConstructor
public class UserWatchedEpisodeController {

    public record EpisodeWatchedRequest(boolean watched) {}
    public record SeasonWatchedRequest(List<Integer> episodeNumbers) {}

    private final UserWatchedEpisodeService watchedEpisodeService;

    @GetMapping
    public ResponseEntity<Map<Integer, List<Integer>>> getWatchedEpisodesBySerie(
        @PathVariable int serieId,
        Principal principal
    ) throws UserException {
        return ResponseEntity.ok(watchedEpisodeService.getWatchedEpisodesBySerie(principal.getName(), serieId));
    }

    @GetMapping("/season/{seasonNumber}")
    public ResponseEntity<List<Integer>> getWatchedEpisodesBySeason(
        @PathVariable int serieId,
        @PathVariable int seasonNumber,
        Principal principal
    ) throws UserException {
        return ResponseEntity.ok(
            watchedEpisodeService.getWatchedEpisodesBySeason(principal.getName(), serieId, seasonNumber)
        );
    }

    @PutMapping("/season/{seasonNumber}/episode/{episodeNumber}")
    public ResponseEntity<Void> setEpisodeWatched(
        @PathVariable int serieId,
        @PathVariable int seasonNumber,
        @PathVariable int episodeNumber,
        @RequestBody EpisodeWatchedRequest request,
        Principal principal
    ) throws UserException {
        watchedEpisodeService.setEpisodeWatched(
            principal.getName(),
            serieId,
            seasonNumber,
            episodeNumber,
            request.watched()
        );
        return ResponseEntity.ok().build();
    }

    @PutMapping("/season/{seasonNumber}")
    public ResponseEntity<List<Integer>> setSeasonWatchedEpisodes(
        @PathVariable int serieId,
        @PathVariable int seasonNumber,
        @RequestBody SeasonWatchedRequest request,
        Principal principal
    ) throws UserException {
        List<Integer> saved = watchedEpisodeService.setSeasonWatchedEpisodes(
            principal.getName(),
            serieId,
            seasonNumber,
            request != null ? request.episodeNumbers() : List.of()
        );
        return ResponseEntity.ok(saved);
    }
}
