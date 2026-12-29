-- Values of the product from the moment it was added to the meal, per 100 g or 100 ml.
-- Nullable until the application fills them for every new position.
ALTER TABLE meal_foods
    ADD COLUMN food_name VARCHAR(60),
    ADD COLUMN food_category VARCHAR(25),
    ADD COLUMN food_type VARCHAR(25),
    ADD COLUMN food_unit VARCHAR(15),
    ADD COLUMN kcal DOUBLE,
    ADD COLUMN proteins DOUBLE,
    ADD COLUMN fats DOUBLE,
    ADD COLUMN carbs DOUBLE;
