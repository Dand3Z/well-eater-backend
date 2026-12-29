-- Positions saved by an older application after V19 have no values; values that already exist stay unchanged.
UPDATE meal_foods mf
    JOIN foods f ON f.id = mf.food_id
    JOIN macronutrients m ON m.id = f.macronutrients_id
SET mf.food_name = COALESCE(mf.food_name, f.name), mf.food_category = COALESCE(mf.food_category, f.category),
    mf.food_type = COALESCE(mf.food_type, f.type), mf.food_unit = COALESCE(mf.food_unit, f.unit),
    mf.kcal = COALESCE(mf.kcal, m.kcal), mf.proteins = COALESCE(mf.proteins, m.proteins),
    mf.fats = COALESCE(mf.fats, m.fats), mf.carbs = COALESCE(mf.carbs, m.carbs);
