package pl.well_eater.service;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pl.well_eater.exception.ApiException;
import pl.well_eater.exception.ErrorCode;
import pl.well_eater.model.FoodCategory;
import pl.well_eater.model.FoodEntity;
import pl.well_eater.model.FoodType;
import pl.well_eater.model.MacroEntity;
import pl.well_eater.repository.FoodRepository;
import pl.well_eater.repository.MacroRepository;
import pl.well_eater.request.CreateFoodRequest;
import pl.well_eater.security.model.RoleEnum;
import pl.well_eater.security.service.ReservedUsernames;

@Service
@RequiredArgsConstructor
public class FoodService {

    private final FoodRepository foodRepository;
    private final MacroRepository macroRepository;

    @Transactional
    public FoodEntity createFood(CreateFoodRequest request, UserDetails principal) {
        MacroEntity macro = new MacroEntity();
        macro = setMacroParams(macro, request);
        FoodEntity food = new FoodEntity();
        food.setToDelete(false);
        return setFoodParams(food, request, principal.getUsername(), macro);
    }

    @Transactional
    public FoodEntity updateFoodById(CreateFoodRequest request, long foodId, UserDetails principal) {
        FoodEntity food = getChangeableFood(foodId, principal);

        MacroEntity macro = food.getMacros();
        setMacroParams(macro, request);
        return setFoodParams(food, request);
    }

    private FoodEntity getChangeableFood(long foodId, UserDetails principal) {
        FoodEntity food = foodRepository.findForChange(foodId).orElseThrow(ApiException::notFound);
        if (!isEditableByCurrentUser(food, principal)) {
            throw ApiException.notFound();
        }
        if (food.isArchived()) {
            throw new ApiException(ErrorCode.PRODUCT_UNAVAILABLE);
        }
        return food;
    }

    private boolean isEditableByCurrentUser(FoodEntity food, UserDetails principal) {
        return isOwner(food, principal) || isAdmin(principal);
    }

    private boolean isAdmin(UserDetails principal) {
        return principal.getAuthorities().contains(new SimpleGrantedAuthority(RoleEnum.ROLE_ADMIN.toString()));
    }

    private boolean isOwner(FoodEntity food, UserDetails principal) {
        return !ReservedUsernames.SYSTEM.equalsIgnoreCase(food.getAddedBy())
                && principal.getUsername().equals(food.getAddedBy());
    }

    private MacroEntity setMacroParams(MacroEntity macro, CreateFoodRequest request) {
        macro.setKcal(request.kcal());
        macro.setProteins(request.proteins());
        macro.setFats(request.fats());
        macro.setCarbs(request.carbs());
        return macroRepository.save(macro);
    }

    private FoodEntity setFoodParams(FoodEntity food, CreateFoodRequest request) {
        String foodName = request.name();
        food.setName(foodName.substring(0, 1).toUpperCase() + foodName.substring(1).toLowerCase());
        food.setCategory(request.category());
        food.setType(request.type());
        food.setUnit(request.unit());
        return foodRepository.save(food);
    }

    private FoodEntity setFoodParams(FoodEntity food, CreateFoodRequest request, String username, MacroEntity macro) {
        food.setAddedBy(username);
        food.setMacros(macro);
        return setFoodParams(food, request);
    }

    public FoodEntity getFoodById(Long foodId) {
        return foodRepository.findById(foodId).orElseThrow(ApiException::notFound);
    }

    /** Must run in the transaction that adds the product to a meal. */
    @Transactional(propagation = Propagation.MANDATORY)
    public FoodEntity getFoodForMeal(long foodId) {
        FoodEntity food = foodRepository.findForUse(foodId).orElseThrow(ApiException::notFound);
        if (food.isToDelete() || food.isArchived()) {
            throw new ApiException(ErrorCode.PRODUCT_UNAVAILABLE);
        }
        return food;
    }

    public Page<FoodEntity> getAllFoods(Pageable pageable) {
        return foodRepository.findAllByToDeleteFalseAndArchivedFalse(pageable);
    }

    @Transactional
    public void archiveFoodById(Long foodId, UserDetails principal) {
        if(!isAdmin(principal)) {
            throw new ApiException(ErrorCode.ACCESS_DENIED);
        }
        foodRepository.findForChange(foodId).orElseThrow(ApiException::notFound).setArchived(true);
    }

    @Transactional
    public void markFoodToDeleteById(Long foodId, UserDetails principal) {
        FoodEntity food = getChangeableFood(foodId, principal);

        food.setToDelete(true);
        foodRepository.save(food);
    }

    @Transactional
    public void unmarkFoodToDeleteById(Long foodId, CreateFoodRequest request, UserDetails principal) {
        FoodEntity food = updateFoodById(request, foodId, principal);
        food.setToDelete(false);
        food.setAddedBy(ReservedUsernames.SYSTEM);
        foodRepository.save(food);
    }

    public Page<FoodEntity> searchFoodByType(FoodType type, Pageable pageable) {
        return foodRepository.findAllByTypeAndToDeleteFalseAndArchivedFalse(type, pageable);
    }

    public Page<FoodEntity> searchFoodByCategory(FoodCategory category, Pageable pageable) {
        return foodRepository.findAllByCategoryAndToDeleteFalseAndArchivedFalse(category, pageable);
    }

    public Page<FoodEntity> searchFoodByCategoryAndType(FoodCategory category, FoodType type, Pageable pageable) {
        return foodRepository.findAllByCategoryAndTypeAndToDeleteFalseAndArchivedFalse(category, type, pageable);
    }

    public Page<FoodEntity> searchFoodBySubstring(String substring, Pageable pageable) {
        return foodRepository.findAllByNameContainingIgnoreCaseAndToDeleteFalseAndArchivedFalse(substring, pageable);
    }

    public Page<FoodEntity> searchFoodAddedByCurrentUser(UserDetails principal, Pageable pageable) {
        return foodRepository.findAllByAddedByAndToDeleteFalseAndArchivedFalse(principal.getUsername(), pageable);
    }

    public Page<FoodEntity> getAllMarkedToDelete(UserDetails principal, Pageable pageable) {
        if(!isAdmin(principal)) {
            throw new ApiException(ErrorCode.ACCESS_DENIED);
        }
        return foodRepository.findAllByToDeleteTrueAndArchivedFalse(pageable);
    }
}
