package fr.charlesmassuard.mymovies_api.model;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import lombok.*;

@NoArgsConstructor
@AllArgsConstructor
@Builder
@Getter
@Setter
@Entity
@Table(
    name = "user_watched_episode",
    uniqueConstraints = @UniqueConstraint(columnNames = {"user_id", "serie_id", "season_number", "episode_number"}),
    indexes = @Index(name = "idx_user_watched_ep_user_serie", columnList = "user_id, serie_id")
)
public class UserWatchedEpisode {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private int id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "serie_id", nullable = false)
    private int serieId;

    @Column(name = "season_number", nullable = false)
    private int seasonNumber;

    @Column(name = "episode_number", nullable = false)
    private int episodeNumber;

    @Column(name = "watched_at", nullable = false)
    private LocalDateTime watchedAt;
}
