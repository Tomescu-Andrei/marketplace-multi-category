INSERT INTO category_attributes (category_id, name, code, data_type, required)
SELECT id, 'Vechime (luni)', 'age_months', 'NUMBER', false
FROM categories
WHERE slug IN ('graphics-cards', 'monitors', 'ram', 'processors', 'motherboards', 'ssds');
