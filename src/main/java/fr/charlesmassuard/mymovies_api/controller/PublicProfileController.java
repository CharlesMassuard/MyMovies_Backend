package fr.charlesmassuard.mymovies_api.controller;

import fr.charlesmassuard.mymovies_api.exceptions.UserException;
import fr.charlesmassuard.mymovies_api.service.PublicProfileService;
import java.security.Principal;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class PublicProfileController {

    private final PublicProfileService publicProfileService;

    @GetMapping("/api/user/profile-settings")
    public ResponseEntity<Map<String, Object>> getProfileSettings(Principal principal) throws UserException {
        return ResponseEntity.ok(publicProfileService.getProfileSettings(principal.getName()));
    }

    @PutMapping("/api/user/profile-settings")
    public ResponseEntity<?> updateProfileSettings(
        @RequestBody Map<String, Object> body,
        Principal principal
    ) {
        try {
            Boolean publicProfile = body.get("publicProfile") instanceof Boolean b ? b : null;
            String profileCode = body.get("username") instanceof String u && !u.isBlank()
                ? u
                : (body.get("profileCode") instanceof String s ? s : null);
            return ResponseEntity.ok(publicProfileService.updateProfileSettings(principal.getName(), publicProfile, profileCode));
        } catch (UserException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @GetMapping("/api/public/profile/{code}")
    public ResponseEntity<?> getPublicProfile(
        @PathVariable String code,
        Principal principal
    ) {
        try {
            String viewerEmail = principal != null ? principal.getName() : null;
            Map<String, Object> profile = publicProfileService.getPublicProfile(code, viewerEmail);
            if (profile == null) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("message", "Profil introuvable ou privé"));
            }
            return ResponseEntity.ok(profile);
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("message", "Profil introuvable ou privé"));
        }
    }
}
