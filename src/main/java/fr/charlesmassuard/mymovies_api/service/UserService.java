package fr.charlesmassuard.mymovies_api.service;

import fr.charlesmassuard.mymovies_api.model.User;
import fr.charlesmassuard.mymovies_api.dto.UserDTO;
import fr.charlesmassuard.mymovies_api.exceptions.UserException;
import fr.charlesmassuard.mymovies_api.repository.UserRepository;
import jakarta.transaction.Transactional;
import fr.charlesmassuard.mymovies_api.config.JwtUtils;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import fr.charlesmassuard.mymovies_api.repository.UserMovieRepository;
import fr.charlesmassuard.mymovies_api.repository.UserFavoritePersonRepository;
import fr.charlesmassuard.mymovies_api.repository.UserNotificationStateRepository;
import fr.charlesmassuard.mymovies_api.repository.UserWatchedEpisodeRepository;
import fr.charlesmassuard.mymovies_api.repository.UserTopItemRepository;
import fr.charlesmassuard.mymovies_api.repository.UserFriendshipRepository;
import java.text.Normalizer;
import java.util.concurrent.ThreadLocalRandom;

import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.MessagingException;
import java.io.UnsupportedEncodingException;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Value;

@Service
public class UserService {

    private static final Pattern EMAIL_PATTERN = Pattern.compile(".+@.+\\..+");
    public static final Pattern USERNAME_PATTERN = Pattern.compile("^[a-z0-9][a-z0-9_-]{2,29}$");

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtils jwtUtils;
    private final UserMovieRepository userMovieRepository;
    private final UserFavoritePersonRepository userFavoritePersonRepository;
    private final UserNotificationStateRepository userNotificationStateRepository;
    private final UserWatchedEpisodeRepository userWatchedEpisodeRepository;
    private final UserTopItemRepository userTopItemRepository;
    private final UserFriendshipRepository userFriendshipRepository;
    private final I18nService i18n;

    private final JavaMailSender mailSender;

    @Value("${app.frontend.url}")
    private String frontendUrl;

    public UserService(UserRepository userRepository, PasswordEncoder passwordEncoder, JwtUtils jwtUtils, UserMovieRepository userMovieRepository, UserFavoritePersonRepository userFavoritePersonRepository, UserNotificationStateRepository userNotificationStateRepository, UserWatchedEpisodeRepository userWatchedEpisodeRepository, UserTopItemRepository userTopItemRepository, UserFriendshipRepository userFriendshipRepository, I18nService i18n, JavaMailSender mailSender) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtUtils = jwtUtils;
        this.userMovieRepository = userMovieRepository;
        this.userFavoritePersonRepository = userFavoritePersonRepository;
        this.userNotificationStateRepository = userNotificationStateRepository;
        this.userWatchedEpisodeRepository = userWatchedEpisodeRepository;
        this.userTopItemRepository = userTopItemRepository;
        this.userFriendshipRepository = userFriendshipRepository;
        this.i18n = i18n;
        this.mailSender = mailSender;
    }

    public synchronized String ensureProfileCode(User user) {
        if (user.getProfileCode() != null && !user.getProfileCode().isBlank()) {
            return user.getProfileCode();
        }
        // Reload fresh from DB in case a parallel request already generated it
        if (user.getId() != null) {
            User fresh = userRepository.findById(user.getId()).orElse(user);
            if (fresh.getProfileCode() != null && !fresh.getProfileCode().isBlank()) {
                user.setProfileCode(fresh.getProfileCode());
                return fresh.getProfileCode();
            }
            user = fresh;
        }
        String normalized = Normalizer.normalize(user.getPseudo() == null ? "user" : user.getPseudo(), Normalizer.Form.NFD)
            .replaceAll("\\p{M}", "")
            .toLowerCase()
            .replaceAll("[^a-z0-9]+", "-")
            .replaceAll("^-+|-+$", "");
        if (normalized.length() > 20) normalized = normalized.substring(0, 20);
        if (normalized.length() < 3) normalized = "user";

        String candidate = normalized;
        int attempts = 0;
        while (userRepository.existsByProfileCodeIgnoreCase(candidate) && attempts < 20) {
            int suffix = ThreadLocalRandom.current().nextInt(1000, 10000);
            candidate = normalized + "-" + suffix;
            attempts++;
        }
        if (userRepository.existsByProfileCodeIgnoreCase(candidate)) {
            candidate = "u-" + UUID.randomUUID().toString().substring(0, 8);
        }
        user.setProfileCode(candidate);
        if (user.getPublicProfile() == null) {
            user.setPublicProfile(false);
        }
        userRepository.save(user);
        return candidate;
    }

    public String normalizeUsername(String raw) {
        if (raw == null) return "";
        String s = raw.trim().toLowerCase();
        if (s.startsWith("@")) s = s.substring(1).trim();
        return s;
    }

    public boolean isUsernameAvailable(String rawUsername) {
        String normalized = normalizeUsername(rawUsername);
        if (!USERNAME_PATTERN.matcher(normalized).matches()) {
            return false;
        }
        return !userRepository.existsByProfileCodeIgnoreCase(normalized);
    }

    public UserDTO createUser(String pseudo, String mail, String password) throws UserException {
        return createUser(pseudo, null, mail, password);
    }

    public UserDTO createUser(String pseudo, String rawUsername, String mail, String password) throws UserException {
        if (pseudo == null || pseudo.isBlank()) {
            throw new UserException(i18n.get("error.pseudoRequired"));
        }
        if (mail == null || mail.isBlank()) {
            throw new UserException(i18n.get("error.emailRequired"));
        }
        if (password == null || password.isBlank()) {
            throw new UserException(i18n.get("error.passwordRequired"));
        }
        pseudo = pseudo.trim();
        mail = mail.trim().toLowerCase();
        if (!EMAIL_PATTERN.matcher(mail).matches()) {
            throw new UserException(i18n.get("error.invalidEmail"));
        }
        if (password.length() < 6) {
            throw new UserException(i18n.get("error.passwordTooShort"));
        }
        if (userRepository.existsByMail(mail)) {
            throw new UserException(i18n.get("error.emailTaken"));
        }

        String chosenUsername = null;
        if (rawUsername != null && !rawUsername.isBlank()) {
            String normalized = normalizeUsername(rawUsername);
            if (!USERNAME_PATTERN.matcher(normalized).matches()) {
                throw new UserException("Le nom d'utilisateur doit contenir 3 à 30 caractères (lettres minuscules, chiffres, - ou _)");
            }
            if (userRepository.existsByProfileCodeIgnoreCase(normalized)) {
                throw new UserException("Ce nom d'utilisateur est déjà pris");
            }
            chosenUsername = normalized;
        }

        User user = User.builder()
                .pseudo(pseudo)
                .mail(mail)
                .password(passwordEncoder.encode(password))
                .registrationDate(LocalDateTime.now())
                .lastLoginDate(LocalDateTime.now())
                .publicProfile(false)
                .profileCode(chosenUsername)
                .build();

        userRepository.save(user);
        String code = chosenUsername != null ? chosenUsername : ensureProfileCode(user);
        return UserDTO.builder()
                .pseudo(user.getPseudo())
                .mail(user.getMail())
                .password(user.getPassword())
                .registrationDate(user.getRegistrationDate())
                .lastLoginDate(user.getLastLoginDate())
                .publicProfile(Boolean.TRUE.equals(user.getPublicProfile()))
                .profileCode(code)
                .username(code)
                .build();
    }

    public UserDTO authenticateUser(String mail, String password) throws UserException {
        if (mail == null || mail.isBlank()) {
            throw new UserException(i18n.get("error.emailRequired"));
        }
        if (password == null || password.isBlank()) {
            throw new UserException(i18n.get("error.passwordRequired"));
        }
        mail = mail.trim().toLowerCase();
        if (!EMAIL_PATTERN.matcher(mail).matches()) {
            throw new UserException(i18n.get("error.invalidEmail"));
        }
        User user = userRepository.findByMail(mail)
                .orElseThrow(() -> new UserException(i18n.get("error.userNotFound")));

        if (!passwordEncoder.matches(password, user.getPassword())) {
            throw new UserException(i18n.get("error.invalidPassword"));
        }

        user.setLastLoginDate(LocalDateTime.now());
        String code = ensureProfileCode(user);
        userRepository.save(user);

        return UserDTO.builder()
                .pseudo(user.getPseudo())
                .mail(user.getMail())
                .password(user.getPassword())
                .registrationDate(user.getRegistrationDate())
                .lastLoginDate(user.getLastLoginDate())
                .publicProfile(Boolean.TRUE.equals(user.getPublicProfile()))
                .profileCode(code)
                .username(code)
                .build();
    }

    public void updateUserPseudo(String mail, String newPseudo) throws UserException {
        if (newPseudo == null || newPseudo.isBlank()) {
            throw new UserException(i18n.get("error.pseudoRequired"));
        }
        User user = userRepository.findByMail(mail)
                .orElseThrow(() -> new UserException(i18n.get("error.userNotFound")));

        newPseudo = newPseudo.trim();

        user.setPseudo(newPseudo);
        userRepository.save(user);
    }

    public String updateUserMail(String currentMail, String newMail, String currentPassword) throws UserException {
        User user = userRepository.findByMail(currentMail)
                .orElseThrow(() -> new UserException(i18n.get("error.userNotFound")));
                
        if (!passwordEncoder.matches(currentPassword, user.getPassword())) {
            throw new UserException(i18n.get("error.currentPassword"));
        }

        if (newMail == null || newMail.isBlank() || !EMAIL_PATTERN.matcher(newMail.trim()).matches()) {
            throw new UserException(i18n.get("error.invalidEmail"));
        }
        newMail = newMail.trim().toLowerCase();
        if (userRepository.existsByMail(newMail)) {
            throw new UserException(i18n.get("error.emailTaken"));
        }

        user.setMail(newMail);
        userRepository.save(user);
        return jwtUtils.generateToken(newMail);
    }

    public void updateUserPassword(String mail, String currentPassword, String newPassword) throws UserException {
        User user = userRepository.findByMail(mail)
                .orElseThrow(() -> new UserException(i18n.get("error.userNotFound")));

        if (newPassword == null || newPassword.isBlank()) {
            throw new UserException(i18n.get("error.passwordRequired"));
        }
        if (newPassword.length() < 6) {
            throw new UserException(i18n.get("error.passwordTooShort"));
        }
        if (!passwordEncoder.matches(currentPassword, user.getPassword())) {
            throw new UserException(i18n.get("error.currentPassword"));
        }

        user.setPassword(passwordEncoder.encode(newPassword));
        userRepository.save(user);
    }

    @Transactional
    public void deleteUser(String mail) throws UserException {
        User user = userRepository.findByMail(mail)
                .orElseThrow(() -> new UserException(i18n.get("error.userNotFound")));

        userMovieRepository.deleteAllByUserId(user.getId());
        userFavoritePersonRepository.deleteAllByUserId(user.getId());
        userNotificationStateRepository.deleteAllByUserId(user.getId());
        userWatchedEpisodeRepository.deleteAllByUserId(user.getId());
        userTopItemRepository.deleteAllByUserId(user.getId());
        userFriendshipRepository.deleteAllByRequesterIdOrAddresseeId(user.getId(), user.getId());

        userRepository.delete(user);
    }

    public void processForgotPassword(String mail) throws UserException {
        User user = userRepository.findByMail(mail)
                .orElseThrow(() -> new UserException(i18n.get("error.userNotFound")));

        //generationdutokenunique
        String token = UUID.randomUUID().toString();
        
        //expirationdans1heure
        user.setResetToken(token);
        user.setResetTokenExpiry(LocalDateTime.now().plusHours(1));
        userRepository.save(user);

        //constructiondelurldynamique
        String resetUrl = frontendUrl + "/reset-password?token=" + token;

        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, "utf-8");
            
            helper.setFrom("charles@charlesmassuard.com", "MyMovies");
            helper.setTo(user.getMail());
            helper.setSubject(i18n.get("auth.resetEmailSubject"));
            
            String mailContent = i18n.get("auth.resetEmailBody") + "\n" 
                            + resetUrl + "\n\n" 
                            + i18n.get("auth.resetEmailExpiry");
            
            helper.setText(mailContent);
            mailSender.send(message);
            
        } catch (MessagingException | UnsupportedEncodingException e) {
            throw new UserException("Erreur lors de l'envoi de l'email");
        }
    }

    public void resetPassword(String token, String newPassword) throws UserException {
        if (newPassword == null || newPassword.isBlank()) {
            throw new UserException(i18n.get("error.passwordRequired"));
        }
        if (newPassword.length() < 6) {
            throw new UserException(i18n.get("error.passwordTooShort"));
        }
        User user = userRepository.findByResetToken(token)
                .orElseThrow(() -> new UserException(i18n.get("error.invalidToken")));

        if (user.getResetTokenExpiry().isBefore(LocalDateTime.now())) {
            throw new UserException(i18n.get("error.expiredToken"));
        }

        user.setPassword(passwordEncoder.encode(newPassword));
        
        user.setResetToken(null);
        user.setResetTokenExpiry(null);
        userRepository.save(user);
    }
}