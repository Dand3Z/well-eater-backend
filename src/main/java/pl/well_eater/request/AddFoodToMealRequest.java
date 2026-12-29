package pl.well_eater.request;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record AddFoodToMealRequest(
        @NotNull Long mealId,
        @NotNull Long foodId,
        @NotNull @Positive @DecimalMax(Numbers.MAX) Double amount) {
}
