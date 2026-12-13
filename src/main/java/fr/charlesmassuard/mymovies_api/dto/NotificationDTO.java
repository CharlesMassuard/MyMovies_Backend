package fr.charlesmassuard.mymovies_api.dto;

import lombok.*;

@NoArgsConstructor
@AllArgsConstructor
@Builder
@Getter
@Setter
public class NotificationDTO {
    private String id;
    private String type; // NEW_SEASON, NEW_EPISODE, WORK_RELEASED, MEDIA_UPDATE, FAVORITE_PERSON_RELEASE, FAVORITE_PERSON_UPCOMING
    private String title;
    private String subtitle;
    private String mediaType; // movie, serie
    private Integer mediaId;
    private Integer personId;
    private String personName;
    private String posterPath;
    private String date; // ISO yyyy-MM-dd
    private boolean showInWatchlist;
    private boolean read;
    private String episodeCode;
    private String profileCode;
    private Long friendshipId;
}
