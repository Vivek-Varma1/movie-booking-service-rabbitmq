package com.vivekvarma1.moviebooking.show.repository;

import com.vivekvarma1.moviebooking.show.entity.ShowSlot;
import com.vivekvarma1.moviebooking.show.entity.ShowStatus;

import java.math.BigDecimal;
import java.time.LocalDate;

public interface ShowSummaryProjection {

    Long getShowId();

    LocalDate getShowDate();

    ShowSlot getShowSlot();

    ShowStatus getStatus();

    Integer getDurationInMinutes();

    Long getScreenId();

    String getScreenName();

    Long getTheatreId();

    String getTheatreName();

    Long getMovieId();

    String getMovieName();

    Long getAvailableSeats();

    Long getTotalSeats();

    BigDecimal getMinimumPrice();
}