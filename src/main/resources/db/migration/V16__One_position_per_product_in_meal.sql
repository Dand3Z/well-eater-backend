-- A product appears once in a meal, with one amount; replaces the ordinary index on the same columns.
ALTER TABLE meal_foods ADD CONSTRAINT uq_meal_id_food_id__meal_foods UNIQUE (meal_id, food_id), DROP INDEX idx_meal_id_food_id_meal__foods;
