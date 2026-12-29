-- From now on an application that does not save these values cannot add products to meals.
ALTER TABLE meal_foods
    MODIFY food_name VARCHAR(60) NOT NULL,
    MODIFY food_category VARCHAR(25) NOT NULL,
    MODIFY food_type VARCHAR(25) NOT NULL,
    MODIFY food_unit VARCHAR(15) NOT NULL,
    MODIFY kcal DOUBLE NOT NULL,
    MODIFY proteins DOUBLE NOT NULL,
    MODIFY fats DOUBLE NOT NULL,
    MODIFY carbs DOUBLE NOT NULL;
