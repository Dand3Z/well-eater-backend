package pl.well_eater.request;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import pl.well_eater.model.FoodCategory;
import pl.well_eater.model.FoodType;
import pl.well_eater.model.UnitType;

/** Nutrition values are given per 100 g or 100 ml. */
public record CreateFoodRequest(
        @NotBlank @Size(max = 60) String name,
        @NotNull FoodCategory category,
        @NotNull FoodType type,
        @NotNull UnitType unit,
        @NotNull @PositiveOrZero @DecimalMax(Numbers.MAX) Double kcal,
        @NotNull @PositiveOrZero @DecimalMax(Numbers.MAX) Double proteins,
        @NotNull @PositiveOrZero @DecimalMax(Numbers.MAX) Double fats,
        @NotNull @PositiveOrZero @DecimalMax(Numbers.MAX) Double carbs) {

    public CreateFoodRequest {
        name = name == null ? null : name.strip();
    }
}
