package fr.charlesmassuard.mymovies_api.controller;

import fr.charlesmassuard.mymovies_api.exceptions.UserException;
import fr.charlesmassuard.mymovies_api.service.FriendshipService;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/user/friends")
@RequiredArgsConstructor
public class FriendshipController {

    private final FriendshipService friendshipService;

    @GetMapping
    public ResponseEntity<Map<String, Object>> getFriendsOverview(Principal principal) throws UserException {
        return ResponseEntity.ok(friendshipService.getFriendsOverview(principal.getName()));
    }

    @GetMapping("/search")
    public ResponseEntity<List<Map<String, Object>>> searchUsers(
        @RequestParam String query,
        Principal principal
    ) throws UserException {
        return ResponseEntity.ok(friendshipService.searchUsers(principal.getName(), query));
    }

    @PostMapping("/request")
    public ResponseEntity<?> sendRequest(
        @RequestBody Map<String, String> body,
        Principal principal
    ) {
        try {
            String code = body.get("username") != null && !body.get("username").isBlank()
                ? body.get("username")
                : body.get("profileCode");
            return ResponseEntity.ok(friendshipService.sendFriendRequest(principal.getName(), code));
        } catch (UserException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping("/{friendshipId}/accept")
    public ResponseEntity<?> acceptRequest(
        @PathVariable Long friendshipId,
        Principal principal
    ) {
        try {
            friendshipService.acceptFriendRequest(principal.getName(), friendshipId);
            return ResponseEntity.ok(Map.of("status", "ACCEPTED"));
        } catch (UserException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @DeleteMapping("/{friendshipId}")
    public ResponseEntity<?> removeFriendship(
        @PathVariable Long friendshipId,
        Principal principal
    ) {
        try {
            friendshipService.removeFriendship(principal.getName(), friendshipId);
            return ResponseEntity.ok(Map.of("status", "REMOVED"));
        } catch (UserException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @GetMapping("/media-activity/{mediaType}/{mediaId}")
    public ResponseEntity<List<Map<String, Object>>> getFriendsActivityForMedia(
        @PathVariable String mediaType,
        @PathVariable int mediaId,
        Principal principal
    ) throws UserException {
        return ResponseEntity.ok(friendshipService.getFriendsActivityForMedia(principal.getName(), mediaType, mediaId));
    }
}
