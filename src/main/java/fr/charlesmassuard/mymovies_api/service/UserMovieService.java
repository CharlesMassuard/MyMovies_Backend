package fr.charlesmassuard.mymovies_api.service;

import org.springframework.stereotype.Service;

import fr.charlesmassuard.mymovies_api.dto.MovieDTO;
import fr.charlesmassuard.mymovies_api.dto.UserMovieResponseDTO;
import fr.charlesmassuard.mymovies_api.exceptions.UserException;
import fr.charlesmassuard.mymovies_api.model.Movie;
import fr.charlesmassuard.mymovies_api.model.Status;
import fr.charlesmassuard.mymovies_api.model.User;
import fr.charlesmassuard.mymovies_api.model.UserMovie;
import fr.charlesmassuard.mymovies_api.repository.MovieRepository;
import fr.charlesmassuard.mymovies_api.repository.UserMovieRepository;
import fr.charlesmassuard.mymovies_api.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import fr.charlesmassuard.mymovies_api.dto.WatchHistoryDTO;
import fr.charlesmassuard.mymovies_api.model.MovieWatchHistory;
import java.util.ArrayList;
import java.util.Comparator;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class UserMovieService {

    private final UserMovieRepository userMovieRepository;
    private final UserRepository userRepository;
    private final MovieRepository movieRepository;
    private final TmdbService tmdbService;
    private final I18nService i18n;
    private static final String UNDEFINED = "UNDEFINED";

    public void addToWatchlist(String userEmail, int movieId) throws UserException {
        User user = userRepository.findByMail(userEmail)
            .orElseThrow(() -> new UserException(i18n.get("error.userNotFound")));
        
        Movie movie = getOrCreateMovie(movieId);
        
        UserMovie userMovie = userMovieRepository.findByUserIdAndMovieId(user.getId(), movieId)
            .orElseGet(() -> UserMovie.builder()
                .user(user)
                .movie(movie)
                .dateAdded(LocalDateTime.now())
                .build());

        userMovie.setStatus(Status.TO_WATCH);
        userMovieRepository.save(userMovie);
    }

    public void rateUserMovie(String userEmail, int movieId, int rating, String comment) throws UserException {
        User user = userRepository.findByMail(userEmail)
            .orElseThrow(() -> new UserException(i18n.get("error.userNotFound")));
        
        Movie movie = getOrCreateMovie(movieId);

        UserMovie userMovie = userMovieRepository.findByUserIdAndMovieId(user.getId(), movieId)
            .orElseGet(() -> UserMovie.builder()
                .user(user)
                .movie(movie)
                .status(Status.WATCHED)
                .dateAdded(LocalDateTime.now())
                .dateViewed(LocalDateTime.now())
                .build());
        
        userMovie.setRating(rating);
        userMovie.setCommentaire(comment);
        userMovie.setStatus(Status.WATCHED);
        
        if(userMovie.getDateViewed() == null){
            userMovie.setDateViewed(LocalDateTime.now());
        }
        userMovieRepository.save(userMovie);
    }

    private Movie getOrCreateMovie(int movieId) {
        return movieRepository.findById(movieId)
            .orElseGet(() -> {
                Map<String, Object> data = tmdbService.getMovieDetailsMap(movieId);
                String releaseDateStr = (String) data.get("release_date");
                LocalDate releaseDate = (releaseDateStr != null && !releaseDateStr.isBlank())
                    ? LocalDate.parse(releaseDateStr)
                    : null;
                int duration = data.get("runtime") instanceof Number n ? n.intValue() : 0;

                Movie movieFromTmdb = Movie.builder()
                    .id(movieId)
                    .title((String) data.get("title"))
                    .releaseDate(releaseDate)
                    .resume((String) data.get("overview"))
                    .posterUrl((String) data.get("poster_path"))
                    .duration(duration)
                    .addedBDDate(LocalDateTime.now())
                    .rate(0)
                    .actors(new java.util.HashSet<>())
                    .directors(new java.util.HashSet<>())
                    .types(new java.util.HashSet<>())
                    .build();
                return movieRepository.save(movieFromTmdb);
            });
    }

    public String getUserMovieStatus(String userEmail, int movieId) throws UserException {
        User user = userRepository.findByMail(userEmail)
            .orElseThrow(() -> new UserException(i18n.get("error.userNotFound")));
        return userMovieRepository.findByUserIdAndMovieId(user.getId(), movieId)
            .map(um -> um.getStatus().name())
            .orElse(UNDEFINED);
    }

    public String getUserMovieWatchedDate(String userEmail, int movieId) throws UserException {
        User user = userRepository.findByMail(userEmail)
            .orElseThrow(() -> new UserException(i18n.get("error.userNotFound")));
        
        return userMovieRepository.findByUserIdAndMovieId(user.getId(), movieId)
            .map(um -> {
                LocalDateTime dateViewed = um.getDateViewed();
                LocalDate dateOnly = dateViewed != null ? dateViewed.toLocalDate() : null;
                return dateOnly != null ? dateOnly.toString() : "NOT_WATCHED_YET";
            })
            .orElse(UNDEFINED);
    }

    public Integer getUserMovieRating(String userEmail, int movieId) throws UserException {
        User user = userRepository.findByMail(userEmail)
            .orElseThrow(() -> new UserException(i18n.get("error.userNotFound")));
            
        return userMovieRepository.findByUserIdAndMovieId(user.getId(), movieId)
            .map(UserMovie::getRating)
            .orElse(-1);
    }

    public String getUserMovieComment(String userEmail, int movieId) throws UserException {
        User user = userRepository.findByMail(userEmail)
            .orElseThrow(() -> new UserException(i18n.get("error.userNotFound")));
        
        return userMovieRepository.findByUserIdAndMovieId(user.getId(), movieId)
            .map(um -> um.getCommentaire() != null ? um.getCommentaire() : "NO_COMMENT")
            .orElse(UNDEFINED);
    }

    public void updateUserMovieStatus(String userEmail, int movieId, String statusStr, String watchedAtStr) throws UserException {
        User user = userRepository.findByMail(userEmail)
            .orElseThrow(() -> new UserException(i18n.get("error.userNotFound")));
        
        Status status;
        try {
            status = Status.valueOf(statusStr);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(i18n.get("error.invalidStatus"), e);
        }
        
        UserMovie userMovie = userMovieRepository.findByUserIdAndMovieId(user.getId(), movieId)
            .orElseThrow(() -> new UserException(i18n.get("error.movieNotFound")));
        
        userMovie.setStatus(status);
        
        if(status == Status.WATCHED) {
            if (watchedAtStr != null && !watchedAtStr.isEmpty()) {
                LocalDate watchedAt = LocalDate.parse(watchedAtStr);
                
                // CORRECTION ICI : Si c'est aujourd'hui, on met l'heure exacte
                if (watchedAt.equals(LocalDate.now())) {
                    userMovie.setDateViewed(LocalDateTime.now());
                } else {
                    userMovie.setDateViewed(watchedAt.atTime(12, 0)); // Midi par défaut
                }
            } else if (userMovie.getDateViewed() == null) {
                userMovie.setDateViewed(LocalDateTime.now());
            }
        } else {
            // Optionnel : Mettre à jour la date d'ajout si le statut passe à "En cours" 
            // pour qu'il remonte aussi à la première place
            userMovie.setDateAdded(LocalDateTime.now());
        }
        
        userMovieRepository.save(userMovie);
    }

    public void deleteUserMovieStatus(String userEmail, int movieId) throws UserException {
        User user = userRepository.findByMail(userEmail)
            .orElseThrow(() -> new UserException(i18n.get("error.userNotFound")));
        
        UserMovie userMovie = userMovieRepository.findByUserIdAndMovieId(user.getId(), movieId)
            .orElseThrow(() -> new UserException(i18n.get("error.movieNotFound")));
        
        userMovieRepository.delete(userMovie);
    }

    public List<UserMovieResponseDTO> getUserMovies(String userEmail) throws UserException {
        User user = userRepository.findByMail(userEmail)
            .orElseThrow(() -> new UserException(i18n.get("error.userNotFound")));
        
        List<UserMovie> userMovies = userMovieRepository.findAllByUserId(user.getId());
        
        return userMovies.stream().map(um -> {
            Movie movie = um.getMovie();
            MovieDTO movieDTO = MovieDTO.builder()
                .id(movie.getId())
                .title(movie.getTitle())
                .releaseDate(movie.getReleaseDate())
                .resume(movie.getResume())
                .posterUrl(movie.getPosterUrl())
                .duration(movie.getDuration())
                .addedBDDate(movie.getAddedBDDate())
                .rate(movie.getRate())
                .build();
            List<WatchHistoryDTO> histories = um.getWatchHistories() == null
                ? List.of()
                : um.getWatchHistories().stream()
                    .map(h -> WatchHistoryDTO.builder()
                        .id(h.getId())
                        .dateViewed(h.getDateViewed())
                        .rating(h.getRating())
                        .comment(h.getCommentaire())
                        .isMain(false)
                        .build())
                    .toList();

            return UserMovieResponseDTO.builder()
                .rating(um.getRating())
                .status(um.getStatus())
                .movie(movieDTO)
                .dateAdded(um.getDateAdded())
                .dateViewed(um.getDateViewed())
                .watchHistories(histories)
                .build();
        }).toList();
    }

    //Nouvelles méthodes dans UserMovieService
    public List<WatchHistoryDTO> getMovieWatchHistory(String userEmail, int movieId) throws UserException {
        User user = userRepository.findByMail(userEmail)
            .orElseThrow(() -> new UserException(i18n.get("error.userNotFound")));
        
        UserMovie userMovie = userMovieRepository.findByUserIdAndMovieId(user.getId(), movieId)
            .orElseThrow(() -> new UserException(i18n.get("error.movieNotFound")));

        List<WatchHistoryDTO> historyList = new ArrayList<>();

        //On ajoute le visionnage historique principal (celui déjà en base)
        if (userMovie.getStatus() == Status.WATCHED) {
            historyList.add(WatchHistoryDTO.builder()
                .dateViewed(userMovie.getDateViewed())
                .rating(userMovie.getRating())
                .comment(userMovie.getCommentaire())
                .isMain(true)
                .build());
        }

        //On ajoute les visionnages successifs
        if (userMovie.getWatchHistories() != null) {
            for (MovieWatchHistory history : userMovie.getWatchHistories()) {
                historyList.add(WatchHistoryDTO.builder()
                    .id(history.getId())
                    .dateViewed(history.getDateViewed())
                    .rating(history.getRating())
                    .comment(history.getCommentaire())
                    .isMain(false)
                    .build());
            }
        }

        //Tri par date décroissante (du plus récent au plus ancien)
        historyList.sort(Comparator.comparing(WatchHistoryDTO::getDateViewed, Comparator.nullsLast(Comparator.reverseOrder())));
        
        return historyList;
    }

    public void addMovieRewatch(String userEmail, int movieId, String dateViewedStr, int rating, String comment) throws UserException {
        User user = userRepository.findByMail(userEmail)
            .orElseThrow(() -> new UserException(i18n.get("error.userNotFound")));
        
        UserMovie userMovie = userMovieRepository.findByUserIdAndMovieId(user.getId(), movieId)
            .orElseThrow(() -> new UserException(i18n.get("error.movieNotFound")));

        LocalDateTime viewDate = LocalDateTime.now();
        if (dateViewedStr != null && !dateViewedStr.isEmpty()) {
            LocalDate parsed = LocalDate.parse(dateViewedStr);
            viewDate = parsed.equals(LocalDate.now()) ? LocalDateTime.now() : parsed.atTime(12, 0);
        }

        MovieWatchHistory newHistory = MovieWatchHistory.builder()
            .dateViewed(viewDate)
            .rating(rating)
            .commentaire(comment)
            .userMovie(userMovie)
            .build();

        if (userMovie.getWatchHistories() == null) {
            userMovie.setWatchHistories(new ArrayList<>());
        }
        userMovie.getWatchHistories().add(newHistory);
        
        userMovieRepository.save(userMovie);
    }

    public void updateMovieRewatch(String userEmail, int movieId, int historyId, String dateViewedStr, int rating, String comment) throws UserException {
        if (rating < 1 || rating > 10) {
            throw new IllegalArgumentException(i18n.get("error.ratingRange"));
        }

        User user = userRepository.findByMail(userEmail)
            .orElseThrow(() -> new UserException(i18n.get("error.userNotFound")));

        UserMovie userMovie = userMovieRepository.findByUserIdAndMovieId(user.getId(), movieId)
            .orElseThrow(() -> new UserException(i18n.get("error.movieNotFound")));

        if (userMovie.getWatchHistories() == null) {
            throw new UserException(i18n.get("error.movieNotFound"));
        }

        MovieWatchHistory target = userMovie.getWatchHistories().stream()
            .filter(h -> h.getId() == historyId)
            .findFirst()
            .orElseThrow(() -> new UserException(i18n.get("error.movieNotFound")));

        if (dateViewedStr != null && !dateViewedStr.isEmpty()) {
            LocalDate parsed = LocalDate.parse(dateViewedStr);
            LocalDateTime viewDate = parsed.equals(LocalDate.now()) ? LocalDateTime.now() : parsed.atTime(12, 0);
            target.setDateViewed(viewDate);
        }
        target.setRating(rating);
        target.setCommentaire(comment);

        userMovieRepository.save(userMovie);
    }

    public void deleteMovieRewatch(String userEmail, int movieId, int historyId) throws UserException {
        User user = userRepository.findByMail(userEmail)
            .orElseThrow(() -> new UserException(i18n.get("error.userNotFound")));
        
        UserMovie userMovie = userMovieRepository.findByUserIdAndMovieId(user.getId(), movieId)
            .orElseThrow(() -> new UserException(i18n.get("error.movieNotFound")));

        if (userMovie.getWatchHistories() != null) {
            userMovie.getWatchHistories().removeIf(h -> h.getId() == historyId);
            userMovieRepository.save(userMovie);
        }
    }
}
