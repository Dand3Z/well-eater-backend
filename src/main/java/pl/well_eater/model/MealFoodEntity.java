package pl.well_eater.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@Entity
@Table(name = "meal_foods")
public class MealFoodEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", unique = true, nullable = false)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "meal_id", nullable = false)
    private MealEntity meal;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "food_id", nullable = false)
    private FoodEntity food;

    @Column(name = "amount", nullable = false)
    private double amount;

    // Values of the product from the moment it was added, per 100 g or 100 ml. Later product changes do not affect them.
    @Column(name = "food_name", nullable = false, updatable = false)
    private String foodName;

    @Enumerated(EnumType.STRING)
    @Column(name = "food_category", nullable = false, updatable = false)
    private FoodCategory foodCategory;

    @Enumerated(EnumType.STRING)
    @Column(name = "food_type", nullable = false, updatable = false)
    private FoodType foodType;

    @Enumerated(EnumType.STRING)
    @Column(name = "food_unit", nullable = false, updatable = false)
    private UnitType foodUnit;

    @Column(name = "kcal", nullable = false, updatable = false)
    private double kcal;

    @Column(name = "proteins", nullable = false, updatable = false)
    private double proteins;

    @Column(name = "fats", nullable = false, updatable = false)
    private double fats;

    @Column(name = "carbs", nullable = false, updatable = false)
    private double carbs;

    public static MealFoodEntity of(MealEntity meal, FoodEntity food, double amount) {
        MealFoodEntity mealFood = new MealFoodEntity();
        mealFood.setMeal(meal);
        mealFood.setFood(food);
        mealFood.setAmount(amount);
        mealFood.setFoodName(food.getName());
        mealFood.setFoodCategory(food.getCategory());
        mealFood.setFoodType(food.getType());
        mealFood.setFoodUnit(food.getUnit());
        mealFood.setKcal(food.getMacros().getKcal());
        mealFood.setProteins(food.getMacros().getProteins());
        mealFood.setFats(food.getMacros().getFats());
        mealFood.setCarbs(food.getMacros().getCarbs());
        return mealFood;
    }
}
