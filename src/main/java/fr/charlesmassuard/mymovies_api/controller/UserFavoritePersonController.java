package fr.charlesmassuard.mymovies_api.controller;

import fr.charlesmassuard.mymovies_api.exceptions.UserException;
import fr.charlesmassuard.mymovies_api.service.UserFavoritePersonService;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/user/favorite-people")
@RequiredArgsConstructor
public class UserFavoritePersonController {

    public record FavoritePersonRequest(String personName, String profilePath) {}

    private final UserFavoritePersonService favoritePersonService;

    @GetMapping
    public ResponseEntity<List<Map<String, Object>>> getFavorites(Principal principal) throws UserException {
        return ResponseEntity.ok(favoritePersonService.getFavoritePeople(principal.getName()));
    }

    @GetMapping("/status/{personId}")
    public ResponseEntity<Boolean> isFavorite(@PathVariable int personId, Principal principal) throws UserException {
        return ResponseEntity.ok(favoritePersonService.isFavorite(principal.getName(), personId));
    }

    @PostMapping("/{personId}")
    public ResponseEntity<Void> addFavorite(
        @PathVariable int personId,
        @RequestBody(required = false) FavoritePersonRequest request,
        Principal principal
    ) throws UserException {
        String name = request != null ? request.personName() : null;
        String profile = request != null ? request.profilePath() : null;
        favoritePersonService.addFavorite(principal.getName(), personId, name, profile);
        return ResponseEntity.ok().build();
    }

    @DeleteMapping("/{personId}")
    public ResponseEntity<Void> removeFavorite(@PathVariable int personId, Principal principal) throws UserException {
        favoritePersonService.removeFavorite(principal.getName(), personId);
        return ResponseEntity.ok().build();
    }
}
