package pl.well_eater.service;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.well_eater.dto.MealsStatsDTO;
import pl.well_eater.exception.ApiException;
import pl.well_eater.model.DietDayEntity;
import pl.well_eater.model.MacroEntity;
import pl.well_eater.model.MealEntity;
import pl.well_eater.model.MealType;
import pl.well_eater.repository.MealRepository;
import pl.well_eater.dto.DietMealDTO;
import pl.well_eater.security.model.RoleEnum;

import java.util.Collection;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class MealService {

    @PersistenceContext
    private final EntityManager entityManager;
    private final MealRepository mealRepository;
    private final MealFoodService mealFoodService;

    public Set<DietMealDTO> initializeEmptyMealsForDietDay(DietDayEntity dietDay) {
        Set<MealEntity> meals = new HashSet<>();
        for(MealType mealType : MealType.values()) {
            MealEntity mealEntity = new MealEntity();
            mealEntity.setType(mealType);
            mealEntity.setDietDay(dietDay);
            meals.add(mealRepository.save(mealEntity));
        }
        return mealFoodService.mapToDietMealDTOs(meals);
    }

    DietMealDTO mapToDietMealDTO(MealEntity meal) {
        return mealFoodService.mapToDietMealDTO(meal);
    }

    Set<DietMealDTO> mapToDietMealDTOs(Collection<MealEntity> meals) {
        Set<DietMealDTO> mealsDtos = mealFoodService.mapToDietMealDTOs(meals);
        return mealsDtos;
    }

    public DietMealDTO addFoodToMeal(long mealId, long foodId, double amount, UserDetails principal) {
        MealEntity meal = mealRepository.findById(mealId).orElseThrow(ApiException::notFound);
        if (!isEditableByCurrentUser(meal, principal)) {
            throw ApiException.notFound();
        }
        return mealFoodService.addFoodToMeal(meal, foodId, amount);
    }

    private boolean isEditableByCurrentUser(MealEntity meal, UserDetails principal) {
        return principal.getUsername().equals(meal.getDietDay().getUsername()) || principal.getAuthorities().contains(new SimpleGrantedAuthority(RoleEnum.ROLE_ADMIN.toString()));
    }

    @Transactional
    public DietMealDTO removeFoodFromMeal(long mealFoodId, UserDetails principal) {
        MealEntity meal = mealFoodService.findMealFor(mealFoodId);
        if (!isEditableByCurrentUser(meal, principal)) {
            throw ApiException.notFound();
        }
        mealFoodService.removeFoodFromMeal(mealFoodId);
        entityManager.clear();
        meal = mealRepository.findById(meal.getId()).orElseThrow(ApiException::notFound);

        return mapToDietMealDTO(meal);
    }

    public DietMealDTO editFoodFromMeal(long mealFoodId, double newAmount, UserDetails principal) {
        MealEntity meal = mealFoodService.findMealFor(mealFoodId);
        if (!isEditableByCurrentUser(meal, principal)) {
            throw ApiException.notFound();
        }
        return mealFoodService.editFoodFromMeal(mealFoodId, newAmount);
    }

    public DietMealDTO getMealById(long mealId, UserDetails principal) {
        Optional<MealEntity> mealOptional = mealRepository.findById(mealId);
        if (mealOptional.isEmpty()) {
            throw ApiException.notFound();
        }
        if (!isEditableByCurrentUser(mealOptional.get(), principal)) {
            throw ApiException.notFound();
        }
        return mealFoodService.mapToDietMealDTO(mealOptional.get());
    }
}
