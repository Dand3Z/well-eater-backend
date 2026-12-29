package pl.well_eater.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import pl.well_eater.model.FoodEntity;
import pl.well_eater.request.CreateFoodRequest;
import pl.well_eater.security.CurrentUser;
import pl.well_eater.service.FoodService;

import static pl.well_eater.controller.PageConfig.preparePageSortedByIdAsc;

@RequiredArgsConstructor
@RestController
@RequestMapping("/api/admin/food")
public class AdminFoodController {

    private final FoodService foodService;

    @PutMapping("/to-delete/unmark/{foodId}")
    public ResponseEntity<?> unmarkFoodToDelete(@Valid @PathVariable("foodId") final Long foodId,
                                                @Valid @RequestBody final CreateFoodRequest request,
                                                @CurrentUser final UserDetails principal) {
        foodService.unmarkFoodToDeleteById(foodId, request, principal);
        return ResponseEntity.ok().build();
    }

    @GetMapping("/get-all-to-delete")
    public ResponseEntity<?> getAllFoodToDelete(@RequestParam(defaultValue = "0") int page,
                                                @RequestParam(defaultValue = "10") int size,
                                                @CurrentUser final UserDetails principal) {
        Page<FoodEntity> foodEntities = foodService.getAllMarkedToDelete(principal, preparePageSortedByIdAsc(page, size));
        return ResponseEntity.ok(foodEntities);
    }

    /** The path keeps its old name for existing clients. */
    @DeleteMapping("/delete/{foodId}")
    public ResponseEntity<?> archiveFoodById(@Valid @PathVariable("foodId") final Long foodId,
                                            @CurrentUser final UserDetails principal) {
        foodService.archiveFoodById(foodId, principal);
        return ResponseEntity.noContent().build();
    }
}
