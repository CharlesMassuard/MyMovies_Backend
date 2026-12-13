package fr.charlesmassuard.mymovies_api.controller;

import fr.charlesmassuard.mymovies_api.exceptions.UserException;
import fr.charlesmassuard.mymovies_api.service.UserStatsService;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/user/stats")
@RequiredArgsConstructor
public class UserStatsController {

    private final UserStatsService userStatsService;

    @GetMapping("/top-artists")
    public ResponseEntity<Map<String, Object>> getTopWatchedArtists(Principal principal) throws UserException {
        return ResponseEntity.ok(userStatsService.getTopWatchedArtists(principal.getName()));
    }

    @GetMapping("/insights")
    public ResponseEntity<Map<String, Object>> getUserInsights(Principal principal) throws UserException {
        return ResponseEntity.ok(userStatsService.getUserInsights(principal.getName()));
    }

    @GetMapping("/sagas")
    public ResponseEntity<List<Map<String, Object>>> getUserSagas(Principal principal) throws UserException {
        return ResponseEntity.ok(userStatsService.getUserSagas(principal.getName()));
    }
}
