package fr.charlesmassuard.mymovies_api.model;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(
    name = "user_top_item",
    uniqueConstraints = {
        @UniqueConstraint(
            name = "uk_user_top_rank",
            columnNames = { "user_id", "category", "rank_position" }
        ),
        @UniqueConstraint(
            name = "uk_user_top_media",
            columnNames = { "user_id", "category", "media_type", "media_id" }
        )
    },
    indexes = {
        @Index(name = "idx_user_top_user_cat", columnList = "user_id, category")
    }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class UserTopItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    /** GLOBAL | MOVIE | SERIE */
    @Column(name = "category", nullable = false, length = 16)
    private String category;

    /** 1..10 */
    @Column(name = "rank_position", nullable = false)
    private int rankPosition;

    /** movie | serie */
    @Column(name = "media_type", nullable = false, length = 16)
    private String mediaType;

    @Column(name = "media_id", nullable = false)
    private int mediaId;

    @Column(name = "title", nullable = false, length = 300)
    private String title;

    @Column(name = "poster_path", length = 300)
    private String posterPath;

    @Column(name = "release_year", length = 16)
    private String releaseYear;
}
