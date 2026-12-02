package fr.charlesmassuard.mymovies_api.controller;

import fr.charlesmassuard.mymovies_api.dto.NotificationDTO;
import fr.charlesmassuard.mymovies_api.exceptions.UserException;
import fr.charlesmassuard.mymovies_api.service.NotificationService;
import java.security.Principal;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/user/notifications")
@RequiredArgsConstructor
public class NotificationController {

    public record NotificationIdsRequest(List<String> ids) {}

    private final NotificationService notificationService;

    @GetMapping
    public ResponseEntity<List<NotificationDTO>> getNotifications(Principal principal) throws UserException {
        return ResponseEntity.ok(notificationService.getUserNotifications(principal.getName()));
    }

    @PostMapping("/read")
    public ResponseEntity<Void> markAsRead(
        @RequestBody NotificationIdsRequest request,
        Principal principal
    ) throws UserException {
        notificationService.markAsRead(principal.getName(), request.ids());
        return ResponseEntity.ok().build();
    }

    @PostMapping("/dismiss")
    public ResponseEntity<Void> dismiss(
        @RequestBody NotificationIdsRequest request,
        Principal principal
    ) throws UserException {
        notificationService.dismiss(principal.getName(), request.ids());
        return ResponseEntity.ok().build();
    }
}
