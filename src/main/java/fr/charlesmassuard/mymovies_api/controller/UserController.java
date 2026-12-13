package fr.charlesmassuard.mymovies_api.controller;

import fr.charlesmassuard.mymovies_api.config.JwtUtils;
import fr.charlesmassuard.mymovies_api.dto.UserDTO;
import fr.charlesmassuard.mymovies_api.exceptions.UserException;
import fr.charlesmassuard.mymovies_api.service.UserService;
import fr.charlesmassuard.mymovies_api.service.I18nService;
import lombok.RequiredArgsConstructor;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.security.Principal;
import org.springframework.dao.DataIntegrityViolationException;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class UserController {

    private static final String MESSAGE = "message";
    private static final String STATUS = "status";
    private static final String ERROR = "error";
    private static final String SUCCESS = "success";
    private static final String TOKEN = "token";
    private static final String REFRESH_TOKEN = "refreshToken";
    private final UserService userService;
    private final JwtUtils jwtUtils;
    private final I18nService i18n;

    @PostMapping("/refresh")
    public ResponseEntity<?> refreshToken(@RequestBody Map<String, String> request) {
        String refreshToken = request.get("refreshToken");
        
        if (refreshToken != null && jwtUtils.validateToken(refreshToken)) {
            String email = jwtUtils.getMailFromToken(refreshToken);
            
            String newAccessToken = jwtUtils.generateToken(email);
            String newRefreshToken = jwtUtils.generateRefreshToken(email);
            
            return ResponseEntity.ok(Map.of(
                "token", newAccessToken,
                "refreshToken", newRefreshToken
            ));
        }
        
        System.out.println("Refus du refreshToken !");
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
    }

    @PostMapping("/login")
    public ResponseEntity<Map<String, Object>> loginUser(@RequestBody Map<String, String> credentials) {
        try {
            String mail = credentials.get("mail");
            String password = credentials.get("password");
            UserDTO user = userService.authenticateUser(mail, password);
            String normalizedMail = mail == null ? null : mail.trim().toLowerCase();
            String token = jwtUtils.generateToken(normalizedMail);
            String refreshToken = jwtUtils.generateRefreshToken(normalizedMail);
            return ResponseEntity.ok(Map.of(
                    STATUS, SUCCESS,
                    MESSAGE, i18n.get("auth.loginSuccess"),
                    TOKEN, token,
                    REFRESH_TOKEN, refreshToken,
                    "user", user
            ));
        } catch (UserException e) { // <-- Remplacement de RuntimeException par UserException
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of(
                STATUS, ERROR,
                MESSAGE, e.getMessage()
            ));
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of(
                    STATUS, ERROR,
                    MESSAGE, i18n.get("error.unexpected")
            ));
        }
    }

    @GetMapping("/check-username")
    public ResponseEntity<Map<String, Object>> checkUsername(@RequestParam String username) {
        String normalized = userService.normalizeUsername(username);
        boolean valid = UserService.USERNAME_PATTERN.matcher(normalized).matches();
        boolean available = valid && userService.isUsernameAvailable(normalized);
        return ResponseEntity.ok(Map.of(
            "username", normalized,
            "valid", valid,
            "available", available
        ));
    }

    @PostMapping("/register")
    public ResponseEntity<Map<String, Object>> addUser(@RequestBody UserDTO user) {
        try {
            String chosenUsername = user.getUsername() != null && !user.getUsername().isBlank()
                ? user.getUsername()
                : user.getProfileCode();
            UserDTO createdUser = userService.createUser(user.getPseudo(), chosenUsername, user.getMail(), user.getPassword());
            String token = jwtUtils.generateToken(createdUser.getMail());
            String refreshToken = jwtUtils.generateRefreshToken(createdUser.getMail());
            return ResponseEntity.ok(Map.of(
                    STATUS, SUCCESS,
                    MESSAGE, i18n.get("auth.registerSuccess"),
                    TOKEN, token,
                    REFRESH_TOKEN, refreshToken,
                    "user", createdUser
            ));
        } catch (UserException e) { // <-- Remplacement ici aussi
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of(
                STATUS, ERROR,
                MESSAGE, e.getMessage()
            ));
        } catch (DataIntegrityViolationException e) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of(
                STATUS, ERROR,
                MESSAGE, i18n.get("error.pseudoTaken")
            ));
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of(
                    STATUS, ERROR,
                    MESSAGE, i18n.get("error.unexpected")
            ));
        }
    }

    @PutMapping("/update/pseudo")
    public ResponseEntity<Map<String, Object>> updateUserPseudo(Principal principal, @RequestBody Map<String, String> request) {
        try {
            String currentMail = principal.getName();
            String newPseudo = request.get("newPseudo");
            userService.updateUserPseudo(currentMail, newPseudo);
            return ResponseEntity.ok(Map.of(
                    STATUS, SUCCESS,
                    MESSAGE, i18n.get("auth.pseudoUpdated")
            ));
        } catch (UserException e) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of(
                STATUS, ERROR,
                MESSAGE, e.getMessage()
            ));
        } catch (DataIntegrityViolationException e) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of(
                STATUS, ERROR,
                MESSAGE, i18n.get("error.pseudoTaken")
            ));
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of(
                    STATUS, ERROR,
                    MESSAGE, i18n.get("error.unexpected")
            ));
        }
    }

    @PutMapping("/update/mail")
    public ResponseEntity<Map<String, Object>> updateUserMail(Principal principal, @RequestBody Map<String, String> request) {
        try {
            String currentMail = principal.getName();
            String newMail = request.get("newMail");
            String currentPassword = request.get("currentPassword");
            String newToken = userService.updateUserMail(currentMail, newMail, currentPassword);
            return ResponseEntity.ok(Map.of(
                    STATUS, SUCCESS,
                    MESSAGE, i18n.get("auth.emailUpdated"),
                    TOKEN, newToken
            ));
        } catch (UserException e) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of(
                STATUS, ERROR,
                MESSAGE, e.getMessage()
            ));
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of(
                    STATUS, ERROR,
                    MESSAGE, i18n.get("error.unexpected")
            ));
        }
    }

    @PutMapping("/update/password")
    public ResponseEntity<Map<String, Object>> updateUserPassword(Principal principal, @RequestBody Map<String, String> request) {
        try {
            String currentMail = principal.getName();
            String newPassword = request.get("newPassword");
            String currentPassword = request.get("oldPassword");
            userService.updateUserPassword(currentMail, currentPassword, newPassword);
            return ResponseEntity.ok(Map.of(
                    STATUS, SUCCESS,
                    MESSAGE, i18n.get("auth.passwordUpdated")
            ));
        } catch (UserException e) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of(
                STATUS, ERROR,
                MESSAGE, e.getMessage()
            ));
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of(
                    STATUS, ERROR,
                    MESSAGE, i18n.get("error.unexpected")
            ));
        }
    }

    @DeleteMapping("/delete")
    public ResponseEntity<Map<String, Object>> deleteUser(Principal principal) {
        try {
            String mail = principal.getName();
            userService.deleteUser(mail);
            return ResponseEntity.ok(Map.of(
                    STATUS, SUCCESS,
                    MESSAGE, i18n.get("auth.userDeleted")
            ));
        } catch (UserException e) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of(
                STATUS, ERROR,
                MESSAGE, e.getMessage()
            ));
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of(
                    STATUS, ERROR,
                    MESSAGE, i18n.get("error.unexpected")
            ));
        }
    }

    @PostMapping("/forgot-password")
    public ResponseEntity<Map<String, Object>> forgotPassword(@RequestBody Map<String, String> request) {
        try {
            String mail = request.get("mail");
            userService.processForgotPassword(mail);
            return ResponseEntity.ok(Map.of(
                    STATUS, SUCCESS,
                    MESSAGE, i18n.get("auth.resetLinkSent")
            ));
        } catch (UserException e) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of(
                STATUS, ERROR,
                MESSAGE, e.getMessage()
            ));
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of(
                    STATUS, ERROR,
                    MESSAGE, i18n.get("error.unexpected")
            ));
        }
    }

    @PostMapping("/reset-password")
    public ResponseEntity<Map<String, Object>> resetPassword(@RequestBody Map<String, String> request) {
        try {
            String token = request.get("token");
            String newPassword = request.get("password");
            userService.resetPassword(token, newPassword);
            return ResponseEntity.ok(Map.of(
                    STATUS, SUCCESS,
                    MESSAGE, i18n.get("auth.passwordUpdated")
            ));
        } catch (UserException e) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of(
                STATUS, ERROR,
                MESSAGE, e.getMessage()
            ));
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of(
                    STATUS, ERROR,
                    MESSAGE, i18n.get("error.unexpected")
            ));
        }
    }
}
