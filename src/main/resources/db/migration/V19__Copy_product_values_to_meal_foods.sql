-- Only current values are known; those overwritten by earlier product changes cannot be recovered.
UPDATE meal_foods mf
    JOIN foods f ON f.id = mf.food_id
    JOIN macronutrients m ON m.id = f.macronutrients_id
SET mf.food_name = f.name, mf.food_category = f.category, mf.food_type = f.type, mf.food_unit = COALESCE(f.unit, 'G'),
    mf.kcal = m.kcal, mf.proteins = m.proteins, mf.fats = m.fats, mf.carbs = m.carbs;
