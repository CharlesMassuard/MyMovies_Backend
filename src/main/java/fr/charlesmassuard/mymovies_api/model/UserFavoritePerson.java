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
    name = "user_favorite_person",
    uniqueConstraints = @UniqueConstraint(columnNames = {"user_id", "person_id"})
)
public class UserFavoritePerson {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private int id;

    @ManyToOne
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "person_id", nullable = false)
    private int personId;

    @Column(name = "person_name", nullable = false)
    private String personName;

    @Column(name = "profile_path")
    private String profilePath;

    @Column(name = "date_added", nullable = false)
    private LocalDateTime dateAdded;
}
