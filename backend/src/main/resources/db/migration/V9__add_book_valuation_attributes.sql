INSERT INTO category_attributes (category_id, name, code, data_type, required)
SELECT id, label, attribute_code, 'TEXT', false
FROM categories CROSS JOIN (VALUES ('ISBN', 'isbn'), ('Starea cărții', 'book_condition')) AS a(label, attribute_code)
WHERE slug = 'books';
