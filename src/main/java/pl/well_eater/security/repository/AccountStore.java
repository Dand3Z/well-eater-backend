package pl.well_eater.security.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import pl.well_eater.repository.DietDayRepository;
import pl.well_eater.repository.FoodRepository;
import pl.well_eater.security.model.UserEntity;
import pl.well_eater.security.service.ReservedUsernames;

/** Creates and deletes accounts together with the data that only refers to them by name. */
@Component
@RequiredArgsConstructor
public class AccountStore {

    private final UserRepository users;
    private final DietDayRepository dietDays;
    private final FoodRepository foods;

    /** The name may have been used before, and the new owner must not get anything that was left. */
    @Transactional
    public UserEntity create(UserEntity user) {
        UserEntity saved = users.saveAndFlush(user);
        removeDataOf(user.getUsername());
        return saved;
    }

    @Transactional
    public void delete(String username) {
        users.deleteAccount(username);
        removeDataOf(username);
    }

    /** Products stay, because other people use them, but no longer point to the person. */
    private void removeDataOf(String username) {
        dietDays.deleteProductsOfMeals(username);
        dietDays.deleteMeals(username);
        dietDays.deleteDays(username);
        foods.changeAuthor(username, ReservedUsernames.SYSTEM);
    }
}
