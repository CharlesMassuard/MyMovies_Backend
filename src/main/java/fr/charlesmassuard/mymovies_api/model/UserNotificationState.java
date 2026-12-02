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
    name = "user_notification_state",
    uniqueConstraints = @UniqueConstraint(columnNames = {"user_id", "notification_key"})
)
public class UserNotificationState {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private int id;

    @ManyToOne
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "notification_key", nullable = false, length = 180)
    private String notificationKey;

    @Column(name = "is_read", nullable = false)
    private boolean read;

    @Column(name = "is_dismissed", nullable = false)
    private boolean dismissed;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;
}
