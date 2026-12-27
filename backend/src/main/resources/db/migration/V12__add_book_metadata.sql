INSERT INTO category_attributes (category_id, name, code, data_type, required)
SELECT c.id, a.label, a.code, a.kind, false
FROM categories c
CROSS JOIN (VALUES
    ('Editură', 'publisher', 'TEXT'),
    ('Anul publicării', 'publication_year', 'NUMBER'),
    ('Limba', 'language', 'TEXT'),
    ('Număr de pagini', 'page_count', 'NUMBER')
) AS a(label, code, kind)
WHERE c.slug = 'books';
