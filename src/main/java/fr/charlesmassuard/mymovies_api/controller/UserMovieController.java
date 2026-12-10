package fr.charlesmassuard.mymovies_api.controller;

import fr.charlesmassuard.mymovies_api.service.UserMovieService;
import fr.charlesmassuard.mymovies_api.service.I18nService;
import fr.charlesmassuard.mymovies_api.dto.UserMovieResponseDTO;
import fr.charlesmassuard.mymovies_api.dto.WatchHistoryDTO;
import fr.charlesmassuard.mymovies_api.exceptions.UserException;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.ResponseEntity;
import java.security.Principal;
import java.util.List;

@RestController
@RequestMapping("/api/user/movies")
@RequiredArgsConstructor
public class UserMovieController {


    public record StatusRequest(String status, String watchedAt) {}
    public record RateRequest(int rating, String comment) {}
    private final UserMovieService userMovieService;
    private final I18nService i18n;
    
    @PostMapping("/to-watch/{movieId}")
    public ResponseEntity<String> addUserFilm(@PathVariable int movieId, Principal principal) throws UserException {
        String userEmail = principal.getName();
        userMovieService.addToWatchlist(userEmail, movieId);
        return ResponseEntity.ok(i18n.get("watchlist.movieAdded"));
    }

    @GetMapping
    public ResponseEntity<List<UserMovieResponseDTO>> getUserMovies(Principal principal) throws UserException {
        String userEmail = principal.getName();
        List<UserMovieResponseDTO> userMovies = userMovieService.getUserMovies(userEmail);
        return ResponseEntity.ok(userMovies);
    }

    @GetMapping("/status/{movieId}")
    public ResponseEntity<String> getUserMovieStatus(@PathVariable int movieId, Principal principal) throws UserException {
        String userEmail = principal.getName();
        String status = userMovieService.getUserMovieStatus(userEmail, movieId);
        return ResponseEntity.ok(status);
    }

    @GetMapping("/watched-date/{movieId}")
    public ResponseEntity<String> getUserMovieWatchedDate(@PathVariable int movieId, Principal principal) throws UserException {
        String userEmail = principal.getName();
        String watchedDate = userMovieService.getUserMovieWatchedDate(userEmail, movieId);
        return ResponseEntity.ok(watchedDate);
    }

    @GetMapping("/rating/{movieId}")
    public ResponseEntity<Integer> getUserMovieRating(@PathVariable int movieId, Principal principal) throws UserException {
        String userEmail = principal.getName();
        Integer rating = userMovieService.getUserMovieRating(userEmail, movieId);
        return ResponseEntity.ok(rating);
    }

    @GetMapping("/comment/{movieId}")
    public ResponseEntity<String> getUserMovieComment(@PathVariable int movieId, Principal principal) throws UserException {
        String userEmail = principal.getName();
        String comment = userMovieService.getUserMovieComment(userEmail, movieId);
        return ResponseEntity.ok(comment);
    }

    @PutMapping("/status/{movieId}")
    public ResponseEntity<String> updateUserMovieStatus(
        @PathVariable int movieId, 
        @RequestBody StatusRequest request, 
        Principal principal
    ) throws UserException {
        String userEmail = principal.getName();
        userMovieService.updateUserMovieStatus(userEmail, movieId, request.status(), request.watchedAt());
        return ResponseEntity.ok(i18n.get("watchlist.movieStatusUpdated"));
    }

    @PutMapping("/rate/{movieId}")
    public ResponseEntity<String> rateUserMovie(
        @PathVariable int movieId, 
        @RequestBody RateRequest request,
        Principal principal
    )throws UserException  {
        String userEmail = principal.getName();
        userMovieService.rateUserMovie(userEmail, movieId, request.rating(), request.comment());
        return ResponseEntity.ok(i18n.get("watchlist.movieRatingUpdated"));
    }

    @DeleteMapping("/status/{movieId}")
    public ResponseEntity<String> deleteUserMovieStatus(@PathVariable int movieId, Principal principal) throws UserException {
        String userEmail = principal.getName();
        userMovieService.deleteUserMovieStatus(userEmail, movieId);
        return ResponseEntity.ok(i18n.get("watchlist.movieRemoved"));
    }

    public record RewatchRequest(String dateViewed, int rating, String comment) {}

    @GetMapping("/history/{movieId}")
    public ResponseEntity<List<WatchHistoryDTO>> getMovieWatchHistory(@PathVariable int movieId, Principal principal) throws UserException {
        String userEmail = principal.getName();
        return ResponseEntity.ok(userMovieService.getMovieWatchHistory(userEmail, movieId));
    }

    @PostMapping("/rewatch/{movieId}")
    public ResponseEntity<String> addMovieRewatch(
        @PathVariable int movieId, 
        @RequestBody RewatchRequest request, 
        Principal principal
    ) throws UserException {
        String userEmail = principal.getName();
        userMovieService.addMovieRewatch(userEmail, movieId, request.dateViewed(), request.rating(), request.comment());
        return ResponseEntity.ok("Nouveau visionnage ajouté");
    }

    @PutMapping("/rewatch/{movieId}/{historyId}")
    public ResponseEntity<String> updateMovieRewatch(
        @PathVariable int movieId,
        @PathVariable int historyId,
        @RequestBody RewatchRequest request,
        Principal principal
    ) throws UserException {
        String userEmail = principal.getName();
        userMovieService.updateMovieRewatch(userEmail, movieId, historyId, request.dateViewed(), request.rating(), request.comment());
        return ResponseEntity.ok("Visionnage modifié");
    }

    @DeleteMapping("/rewatch/{movieId}/{historyId}")
    public ResponseEntity<String> deleteMovieRewatch(
        @PathVariable int movieId,
        @PathVariable int historyId,
        Principal principal
    ) throws UserException {
        String userEmail = principal.getName();
        userMovieService.deleteMovieRewatch(userEmail, movieId, historyId);
        return ResponseEntity.ok("Visionnage supprimé");
    }
}
