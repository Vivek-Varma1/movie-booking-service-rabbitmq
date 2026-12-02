package com.vivekvarma1.moviebooking.show.repository;

import com.vivekvarma1.moviebooking.event.entity.Movie;
import com.vivekvarma1.moviebooking.show.entity.Show;

import com.vivekvarma1.moviebooking.show.entity.ShowSlot;
import com.vivekvarma1.moviebooking.show.entity.ShowSeatStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface ShowRepository extends JpaRepository<Show, Long> {

    boolean existsByScreenIdAndShowDateAndShowSlot(
            Long screenId,
            LocalDate showDate,
            ShowSlot showSlot
    );

    List<Show> findAllByMovie(Movie movie);

    List<Show>findByShowDateGreaterThanEqual(LocalDate showDateIsGreaterThan);

    List<Show>findByShowDateAfter(LocalDate showDateIsGreaterThan);

    @Query("""
        select s.id as showId,
               s.showDate as showDate,
               s.showSlot as showSlot,
               s.status as status,
               m.durationInMinutes as durationInMinutes,
               sc.id as screenId,
               sc.name as screenName,
               t.id as theatreId,
               t.name as theatreName,
               m.id as movieId,
               m.movieName as movieName,
               sum(case when ss.status = :availableStatus then 1 else 0 end) as availableSeats,
               count(ss.id) as totalSeats,
               min(ss.price) as minimumPrice
        from Show s
        join s.movie m
        join s.screen sc
        left join sc.theatre t
        left join s.showSeats ss
        where s.showDate > :today
        group by s.id, s.showDate, s.showSlot, s.status,
                 m.durationInMinutes, sc.id, sc.name,
                 t.id, t.name, m.id, m.movieName
        """)
    List<ShowSummaryProjection> findUpcomingShowSummaries(
            @Param("today") LocalDate today,
            @Param("availableStatus") ShowSeatStatus availableStatus
    );

    //    @Query("""
//select distinct s.showDate
//from Show s
//join s.screen sc
//join sc.theatre t
//where s.movie.id = :movieId
//and t.city.id = :cityId
//and s.status =
//com.vivekvarma1.moviebooking.show.entity.ShowStatus.OPEN_FOR_BOOKING
//order by s.showDate
//""")
//    List<LocalDate> findAvailableDates(
//            @Param("movieId") Long movieId,
//            @Param("cityId") Long cityId
//    );
    @Query("""
select distinct s.showDate
from Show s
join s.screen sc
join sc.theatre t
where s.movie.id = :movieId
and t.city.id = :cityId
and s.status =
com.vivekvarma1.moviebooking.show.entity.ShowStatus.OPEN_FOR_BOOKING
and s.showDate >= :today
order by s.showDate
""")
    List<LocalDate> findAvailableDates(
            @Param("movieId") Long movieId,
            @Param("cityId") Long cityId,
            @Param("today") LocalDate today
    );
    @Query("""
select distinct s
from Show s
join fetch s.screen sc
join fetch sc.theatre t
join fetch t.city c
where s.movie.id = :movieId
and c.id = :cityId
and s.showDate = :showDate
and s.status =
com.vivekvarma1.moviebooking.show.entity.ShowStatus.OPEN_FOR_BOOKING
order by t.name, s.showSlot
""")
    List<Show> findShowsByMovieAndCityAndDate(
            @Param("movieId") Long movieId,
            @Param("cityId") Long cityId,
            @Param("showDate") LocalDate showDate
    );
    @Query("""
select distinct s.movie
from Show s
join s.screen sc
join sc.theatre t
where t.city.id = :cityId
and s.status =
com.vivekvarma1.moviebooking.show.entity.ShowStatus.OPEN_FOR_BOOKING
and s.showDate >= :today
and s.movie.movieStatus <> com.vivekvarma1.moviebooking.event.entity.MovieStatus.ENDED
order by s.movie.releaseDate desc
""")
    List<Movie> findMoviesByCity(
            @Param("cityId") Long cityId,
            @Param("today") LocalDate today
    );
    @Query("""
select distinct s.movie
from Show s
join s.screen sc
join sc.theatre t
where lower(s.movie.movieName)
like lower(concat('%',:query,'%'))
and t.city.id=:cityId
and s.status =OPEN_FOR_BOOKING
""")
    List<Movie> searchMoviesByCity(
            String query,
            Long cityId
    );


    @Query("""
select distinct s
from Show s
left join fetch s.showSeats
join fetch s.movie
join fetch s.screen
where s.id = :showId
""")
    Optional<Show> findByIdWithDetails(Long showId);

    @Query("""
SELECT distinct s
FROM Show s
JOIN FETCH s.screen sc
JOIN FETCH sc.theatre t
WHERE s.movie = :movie
""")
    List<Show> findAllByMovieWithScreenAndTheatre(
            @Param("movie") Movie movie
    );
    boolean existsByScreenId(Long screenId);

    List<Show> findByMovieId(Long movieId);

}



//    @Query("""
//SELECT COUNT(s) > 0
//FROM Show s
//WHERE s.screen.id = :screenId
//AND s.status <> com.vivekvarma1.moviebooking.show.entity.ShowStatus.CANCELLED
//AND s.startTime < :newEndTime
//AND s.endTime > :newStartTime
//""")
//    boolean existsConflictingShow(
//            Long screenId,
//            LocalDateTime newStartTime,
//            LocalDateTime newEndTime
//    );
//
//    @Query("""
//    SELECT s
//    FROM Show s
//    JOIN FETCH s.screen sc
//    JOIN FETCH sc.theatre
//    WHERE s.movie = :movie
//""")
//    List<Show> findAllByMovieWithScreenAndTheatre(
//            @Param("movie") Movie movie
//    );
//
////    boolean existsByScreenIdAndStartTimeLessThanAndEndTimeGreaterThan(
////            Long screenId,
////            LocalDateTime endTime,
////            LocalDateTime startTime
////    );
//List<Show> findAllByMovie(Movie movie);
//
//}