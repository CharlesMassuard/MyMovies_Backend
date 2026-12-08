package fr.charlesmassuard.mymovies_api.dto;

import lombok.*;

@NoArgsConstructor
@AllArgsConstructor
@Builder
@Getter
@Setter
public class CalendarEventDTO {
    private String id;
    private String type; // MOVIE_RELEASE, SERIE_RELEASE, EPISODE_AIR, FAVORITE_PERSON
    private String date; // ISO yyyy-MM-dd
    private String title;
    private String subtitle;
    private String episodeCode;
    private String mediaType; // movie, serie
    private Integer mediaId;
    private Integer personId;
    private String personName;
    private String posterPath;
    private String userStatus; // TO_WATCH, WATCHING, WATCHED, DROPPED or null
}
