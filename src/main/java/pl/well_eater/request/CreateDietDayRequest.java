package pl.well_eater.request;

import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;

public record CreateDietDayRequest(@NotNull LocalDate dietDate) {
}
