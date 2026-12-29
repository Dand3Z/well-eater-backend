package pl.well_eater.service;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.well_eater.dto.DietFoodDTO;
import pl.well_eater.dto.DietMacroDTO;
import pl.well_eater.dto.DietMealDTO;
import pl.well_eater.dto.MealsStatsDTO;
import pl.well_eater.exception.ApiException;
import pl.well_eater.model.FoodEntity;
import pl.well_eater.model.MealEntity;
import pl.well_eater.model.MealFoodEntity;
import pl.well_eater.repository.MealFoodRepository;

import java.util.Collection;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class MealFoodService {

    @PersistenceContext
    private final EntityManager entityManager;
    private final MealFoodRepository mealFoodRepository;
    private final FoodService foodService;

    DietMealDTO mapToDietMealDTO(MealEntity meal) {
        DietMealDTO mealDTO = new DietMealDTO();
        mealDTO.setMealId(meal.getId());
        mealDTO.setMealType(meal.getType());
        if(hasFoodsAttached(meal)) {
            meal.getMealFoods().forEach(mealFood -> {
                DietFoodDTO dietFood = mapToDietFoodDTO(mealFood);
                mealDTO.getFoods().add(dietFood);
            });
        }
        mealDTO.setStats(calculateMealStats(meal));
        return mealDTO;
    }

    Set<DietMealDTO> mapToDietMealDTOs(Collection<MealEntity> meals) {
        return meals.stream()
                .map(meal -> {
                    DietMealDTO dietMealDto = mapToDietMealDTO(meal);
                    dietMealDto.setStats(calculateMealStats(meal));
                    return dietMealDto;
                })
                .collect(Collectors.toSet());
    }

    /** Uses only values saved with the meal, never the current product. */
    private DietFoodDTO mapToDietFoodDTO(MealFoodEntity mealFood) {
        DietFoodDTO foodDto = new DietFoodDTO();
        foodDto.setFoodId(mealFood.getFood().getId());
        foodDto.setName(mealFood.getFoodName());
        foodDto.setCategory(mealFood.getFoodCategory());
        foodDto.setFoodType(mealFood.getFoodType());
        foodDto.setUnit(mealFood.getFoodUnit());
        foodDto.setMealFoodId(mealFood.getId());
        foodDto.setAmount(mealFood.getAmount());
        foodDto.setMacros(mapToDietMacroDTO(mealFood));
        return foodDto;
    }

    private DietMacroDTO mapToDietMacroDTO(MealFoodEntity mealFood) {
        DietMacroDTO macroDTO = new DietMacroDTO();
        macroDTO.setKcal(mealFood.getKcal());
        macroDTO.setProteins(mealFood.getProteins());
        macroDTO.setFats(mealFood.getFats());
        macroDTO.setCarbs(mealFood.getCarbs());
        return macroDTO;
    }

    private boolean hasFoodsAttached(MealEntity meal) {
        return !meal.getMealFoods().isEmpty();
    }

    @Transactional
    public DietMealDTO addFoodToMeal(MealEntity meal, Long foodId, double amount) {
        FoodEntity food = foodService.getFoodForMeal(foodId);
        if (mealFoodRepository.existsByMealAndFood(meal, food)) {
            throw ApiException.conflict();
        }
        mealFoodRepository.save(MealFoodEntity.of(meal, food, amount));
        entityManager.flush();
        entityManager.refresh(meal);
        return mapToDietMealDTO(meal);
    }

    MealEntity findMealFor(long mealFoodId) {
        Optional<MealFoodEntity> mealFood = mealFoodRepository.findById(mealFoodId);
        if (mealFood.isEmpty()) {
            throw ApiException.notFound();
        }
        return mealFood.get().getMeal();
    }

    public void removeFoodFromMeal(long mealFoodId) {
        mealFoodRepository.deleteById(mealFoodId);
    }

    @Transactional
    public DietMealDTO editFoodFromMeal(long mealFoodId, double newAmount){
        Optional<MealFoodEntity> mealFood = mealFoodRepository.findById(mealFoodId);
        if (mealFood.isEmpty()) {
            throw ApiException.notFound();
        }
        MealFoodEntity mealFoodEntity = mealFood.get();
        mealFoodEntity.setAmount(newAmount);
        mealFoodEntity = mealFoodRepository.save(mealFoodEntity);
        entityManager.flush();
        entityManager.refresh(mealFoodEntity);
        return mapToDietMealDTO(mealFoodEntity.getMeal());
    }

    MealsStatsDTO calculateMealsStats(Collection<MealEntity> meals) {
        MealsStatsDTO mealsStatsDTO = new MealsStatsDTO();
        meals.forEach(meal -> calculateMealStats(meal, mealsStatsDTO));
        return mealsStatsDTO;
    }

    MealsStatsDTO calculateMealStats(MealEntity meal) {
        MealsStatsDTO mealsStatsDTO = new MealsStatsDTO();
        return calculateMealStats(meal, mealsStatsDTO);
    }

    MealsStatsDTO calculateMealStats(MealEntity meal, MealsStatsDTO mealsStatsDTO) {
        meal.getMealFoods().forEach(mealFoods -> {
            double amount = mealFoods.getAmount();
            mealsStatsDTO.setKcal(calculateMacroValue(mealsStatsDTO.getKcal(), mealFoods.getKcal(), amount));
            mealsStatsDTO.setProteins(calculateMacroValue(mealsStatsDTO.getProteins(), mealFoods.getProteins(), amount));
            mealsStatsDTO.setFats(calculateMacroValue(mealsStatsDTO.getFats(), mealFoods.getFats(), amount));
            mealsStatsDTO.setCarbs(calculateMacroValue(mealsStatsDTO.getCarbs(), mealFoods.getCarbs(), amount));
        });
        return mealsStatsDTO;
    }

    private double calculateMacroValue(double actualSum, double macroValue, double amount) {
        double value = actualSum + macroValue * amount / 100;
        return Math.round(value * 100) / 100.0;
    }

}
