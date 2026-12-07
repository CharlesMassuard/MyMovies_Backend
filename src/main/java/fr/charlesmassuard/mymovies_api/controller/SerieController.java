package fr.charlesmassuard.mymovies_api.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import fr.charlesmassuard.mymovies_api.service.TmdbService;

@RestController
@RequestMapping("/api/series")
@RequiredArgsConstructor
public class SerieController {

    private final TmdbService tmdb;

    @GetMapping("/trending")
    public String trendingSeries() {
        return tmdb.getTrendingSeries();
    }

    @GetMapping("/trending/day")
    public String trendingSeriesDay() {
        return tmdb.getTrendingSeriesDay();
    }

    @GetMapping("/upcoming")
    public String upcomingSeries() {
        return tmdb.getUpcomingSeries();
    }

    @GetMapping("/christmas")
    public String christmasSeries() {
        return tmdb.getChristmasSeries();
    }

    @GetMapping("/genres")
    public String serieGenres() {
        return tmdb.getSerieGenres();
    }

    @GetMapping("/discover")
    public String discoverSeries(
        @RequestParam(required = false) String genre,
        @RequestParam(required = false) Integer year,
        @RequestParam(required = false) Double minRating,
        @RequestParam(required = false) String sortBy,
        @RequestParam(required = false) String provider,
        @RequestParam(defaultValue = "1") int page
    ) {
        return tmdb.discoverSeries(genre, year, minRating, sortBy, provider, page);
    }

    @GetMapping("/search")
    public String searchSeries(@RequestParam String query) {
        return tmdb.searchSeries(query);
    }

    @GetMapping("/{id}")
    public String getSerieDetails(@PathVariable String id) {
        return tmdb.getSerieDetails(id);
    }

    @GetMapping("/{id}/credits")
    public String getSerieCredits(@PathVariable String id) {
        return tmdb.getSerieCredits(id);
    }

    @GetMapping("/{id}/season/{seasonNumber}")
    public String getSerieSeasonDetails(@PathVariable String id, @PathVariable String seasonNumber) {
        return tmdb.getSerieSeasonDetails(id, seasonNumber);
    }

    @GetMapping("/{id}/season/{seasonNumber}/episode/{episodeNumber}")
    public String getSerieEpisodeDetails(@PathVariable String id, @PathVariable String seasonNumber, @PathVariable String episodeNumber) {
        return tmdb.getSerieEpisodeDetails(id, seasonNumber, episodeNumber);
    }

    //Nouvelles-routes-pour-le-front
    @GetMapping("/{id}/similar")
    public String getSimilarSeries(@PathVariable String id) {
        return tmdb.getSerieSimilar(id);
    }

    @GetMapping("/{id}/videos")
    public String getSerieVideos(@PathVariable String id) {
        return tmdb.getSerieVideos(id);
    }

    @GetMapping("/{id}/providers")
    public String getSerieProviders(@PathVariable String id) {
        return tmdb.getSerieProviders(id);
    }
}