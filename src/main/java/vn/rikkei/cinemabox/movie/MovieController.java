package vn.rikkei.cinemabox.movie;

import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.rikkei.cinemabox.showtime.ShowtimeResponse;

@RestController
@RequestMapping("/api/movies")
public class MovieController {

    private final MovieService movieService;

    public MovieController(MovieService movieService) {
        this.movieService = movieService;
    }

    // API mẫu có sẵn
    @GetMapping("/{id}")
    public MovieResponse getById(@PathVariable Long id) {
        return movieService.getById(id);
    }

    // API mẫu có sẵn
    @GetMapping
    public List<MovieResponse> list(
            @RequestParam(required = false) String genre
    ) {
        return movieService.list(genre);
    }

    // Bài 4.1.4
    @GetMapping("/{id}/showtimes")
    public List<ShowtimeResponse> getShowtimes(
            @PathVariable Long id
    ) {
        return movieService.getShowtimes(id);
    }
}