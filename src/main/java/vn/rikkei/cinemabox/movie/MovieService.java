package vn.rikkei.cinemabox.movie;

import java.util.List;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.rikkei.cinemabox.common.ResourceNotFoundException;
import vn.rikkei.cinemabox.showtime.Showtime;
import vn.rikkei.cinemabox.showtime.ShowtimeRepository;
import vn.rikkei.cinemabox.showtime.ShowtimeResponse;

@Service
@Transactional(readOnly = true)
public class MovieService {

    private final MovieRepository movieRepository;
    private final ShowtimeRepository showtimeRepository;

    public MovieService(
            MovieRepository movieRepository,
            ShowtimeRepository showtimeRepository
    ) {
        this.movieRepository = movieRepository;
        this.showtimeRepository = showtimeRepository;
    }

    // API mẫu có sẵn
    public MovieResponse getById(Long id) {
        Movie movie = movieRepository.findById(id)
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Không tìm thấy phim id=" + id
                        )
                );

        return MovieResponse.from(movie);
    }

    // API mẫu có sẵn
    public List<MovieResponse> list(String genre) {
        List<Movie> movies =
                (genre == null || genre.isBlank())
                ? movieRepository.findAll(
                        Sort.by("title").ascending()
                )
                : movieRepository.findByGenreOrderByTitleAsc(
                        genre.trim().toUpperCase()
                );

        return movies.stream()
                .map(MovieResponse::from)
                .toList();
    }

    // Bài 4.1.4
    public List<ShowtimeResponse> getShowtimes(Long id) {

        if (!movieRepository.existsById(id)) {
            throw new ResourceNotFoundException(
                    "Không tìm thấy phim id=" + id
            );
        }

        List<Showtime> showtimes = showtimeRepository
                .findByMovie_IdOrderByStartTimeAsc(id);

        return showtimes.stream()
                .map(ShowtimeResponse::from)
                .toList();
    }
}