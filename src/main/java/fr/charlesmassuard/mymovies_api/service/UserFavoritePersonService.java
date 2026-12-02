package fr.charlesmassuard.mymovies_api.service;

import fr.charlesmassuard.mymovies_api.exceptions.UserException;
import fr.charlesmassuard.mymovies_api.model.User;
import fr.charlesmassuard.mymovies_api.model.UserFavoritePerson;
import fr.charlesmassuard.mymovies_api.repository.UserFavoritePersonRepository;
import fr.charlesmassuard.mymovies_api.repository.UserRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class UserFavoritePersonService {

    private final UserFavoritePersonRepository favoritePersonRepository;
    private final UserRepository userRepository;
    private final I18nService i18n;

    public List<Map<String, Object>> getFavoritePeople(String userEmail) throws UserException {
        User user = userRepository.findByMail(userEmail)
            .orElseThrow(() -> new UserException(i18n.get("error.userNotFound")));

        return favoritePersonRepository.findAllByUserId(user.getId()).stream()
            .map(fp -> Map.<String, Object>of(
                "personId", fp.getPersonId(),
                "personName", fp.getPersonName(),
                "profilePath", fp.getProfilePath() != null ? fp.getProfilePath() : "",
                "dateAdded", fp.getDateAdded().toString()
            ))
            .toList();
    }

    public boolean isFavorite(String userEmail, int personId) throws UserException {
        User user = userRepository.findByMail(userEmail)
            .orElseThrow(() -> new UserException(i18n.get("error.userNotFound")));
        return favoritePersonRepository.existsByUserIdAndPersonId(user.getId(), personId);
    }

    public void addFavorite(String userEmail, int personId, String name, String profilePath) throws UserException {
        User user = userRepository.findByMail(userEmail)
            .orElseThrow(() -> new UserException(i18n.get("error.userNotFound")));

        if (favoritePersonRepository.existsByUserIdAndPersonId(user.getId(), personId)) {
            return;
        }

        UserFavoritePerson entity = UserFavoritePerson.builder()
            .user(user)
            .personId(personId)
            .personName((name != null && !name.isBlank()) ? name : "Person #" + personId)
            .profilePath(profilePath)
            .dateAdded(LocalDateTime.now())
            .build();
        favoritePersonRepository.save(entity);
    }

    public void removeFavorite(String userEmail, int personId) throws UserException {
        User user = userRepository.findByMail(userEmail)
            .orElseThrow(() -> new UserException(i18n.get("error.userNotFound")));
        favoritePersonRepository.deleteByUserIdAndPersonId(user.getId(), personId);
    }
}
