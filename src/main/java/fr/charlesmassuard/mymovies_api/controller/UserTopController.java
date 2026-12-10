package fr.charlesmassuard.mymovies_api.controller;

import fr.charlesmassuard.mymovies_api.exceptions.UserException;
import fr.charlesmassuard.mymovies_api.service.UserTopService;
import fr.charlesmassuard.mymovies_api.service.UserTopService.TopItemInput;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/user/tops")
@RequiredArgsConstructor
public class UserTopController {

    private final UserTopService userTopService;

    @GetMapping
    public ResponseEntity<Map<String, List<Map<String, Object>>>> getAllTops(Principal principal) throws UserException {
        return ResponseEntity.ok(userTopService.getAllTops(principal.getName()));
    }

    @PutMapping("/{category}")
    public ResponseEntity<List<Map<String, Object>>> saveTop(
        @PathVariable String category,
        @RequestBody List<TopItemInput> items,
        Principal principal
    ) throws UserException {
        return ResponseEntity.ok(userTopService.saveTop(principal.getName(), category, items));
    }
}
