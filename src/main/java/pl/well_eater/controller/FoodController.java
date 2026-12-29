package pl.well_eater.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.userdetails.UserDetails;
import pl.well_eater.exception.ApiException;
import pl.well_eater.model.FoodCategory;
import pl.well_eater.model.FoodEntity;
import pl.well_eater.model.FoodType;
import pl.well_eater.request.CreateFoodRequest;
import pl.well_eater.security.CurrentUser;
import pl.well_eater.service.FoodService;

import java.net.URI;

import static pl.well_eater.controller.PageConfig.preparePageSortedByNameAsc;

@RequiredArgsConstructor
@RestController
@RequestMapping("/api/user/food")
public class FoodController {

    /** Length of the longest product name. */
    private static final int MAX_SEARCHED_TEXT = 60;

    private final FoodService foodService;

    @PostMapping("/create")
    public ResponseEntity<?> createNewFood(@Valid @RequestBody final CreateFoodRequest request,
                                          @CurrentUser final UserDetails principal) {
        FoodEntity food = foodService.createFood(request, principal);
        return ResponseEntity.created(URI.create("/api/user/food/get/" + food.getId())).body(food);
    }

    @GetMapping("/get/{foodId}")
    public ResponseEntity<?> getFoodById(@Valid @PathVariable("foodId") final Long foodId) {
        FoodEntity food = foodService.getFoodById(foodId);
        return ResponseEntity.ok(food);
    }

    @PutMapping("/update/{foodId}")
    public ResponseEntity<?> updateFoodById(@Valid @RequestBody final CreateFoodRequest request,
                                            @Valid @PathVariable("foodId") final Long foodId,
                                            @CurrentUser final UserDetails principal
                                            ) {
        FoodEntity food = foodService.updateFoodById(request, foodId, principal);
        return ResponseEntity.ok(food);
    }

    @GetMapping("/search/by-category")
    public ResponseEntity<?> searchFoodByCategory(@RequestParam FoodCategory category,
                                                     @RequestParam(defaultValue = "0") int page,
                                                     @RequestParam(defaultValue = "10") int size) {
        Page<FoodEntity> foodEntities = foodService.searchFoodByCategory(category, preparePageSortedByNameAsc(page, size));
        return ResponseEntity.ok(foodEntities);
    }

    @GetMapping("/get-all")
    public ResponseEntity<?> getAllFood(@RequestParam(defaultValue = "0") int page,
                                        @RequestParam(defaultValue = "10") int size) {
        Page<FoodEntity> foodEntities = foodService.getAllFoods(preparePageSortedByNameAsc(page, size));
        return ResponseEntity.ok(foodEntities);
    }

    @GetMapping("/search/by-type")
    public ResponseEntity<?> searchFoodByType(@RequestParam FoodType type,
                                                 @RequestParam(defaultValue = "0") int page,
                                                 @RequestParam(defaultValue = "10") int size) {
        Page<FoodEntity> foodEntities = foodService.searchFoodByType(type, preparePageSortedByNameAsc(page, size));
        return ResponseEntity.ok(foodEntities);
    }

    @GetMapping("/search/by-category-and-type")
    public ResponseEntity<?> searchFoodByCategoryAndType(
                                                @RequestParam FoodCategory category,
                                                @RequestParam FoodType type,
                                                @RequestParam(defaultValue = "0") int page,
                                     @          RequestParam(defaultValue = "10") int size) {
        Page<FoodEntity> foodEntities = foodService.searchFoodByCategoryAndType(category, type, preparePageSortedByNameAsc(page, size));
        return ResponseEntity.ok(foodEntities);
    }

    @GetMapping("/search/by-text")
    public ResponseEntity<?> searchFoodBySubstring(@RequestParam String text,
                                                   @RequestParam(defaultValue = "0") int page,
                                                   @RequestParam(defaultValue = "10") int size) {
        if (text.length() > MAX_SEARCHED_TEXT) {
            throw ApiException.invalidField("text", "TOO_LONG", "Szukany tekst może mieć najwyżej " + MAX_SEARCHED_TEXT + " znaków.");
        }
        Page<FoodEntity> foodEntities = foodService.searchFoodBySubstring(text, preparePageSortedByNameAsc(page, size));
        return ResponseEntity.ok(foodEntities);
    }

    @GetMapping("/search/created-by-me")
    public ResponseEntity<?> searchFoodAddedByCurrentUser(@CurrentUser final UserDetails principal,
                                                          @RequestParam(defaultValue = "0") int page,
                                                          @RequestParam(defaultValue = "10") int size) {
        Page<FoodEntity> foodEntities = foodService.searchFoodAddedByCurrentUser(principal, preparePageSortedByNameAsc(page, size));
        return ResponseEntity.ok(foodEntities);
    }

    @PatchMapping("/to-delete/mark/{foodId}")
    public ResponseEntity<?> markFoodToDelete(@Valid @PathVariable("foodId") final Long foodId,
                                              @CurrentUser final UserDetails principal) {
        foodService.markFoodToDeleteById(foodId, principal);
        return ResponseEntity.ok().build();
    }
}
