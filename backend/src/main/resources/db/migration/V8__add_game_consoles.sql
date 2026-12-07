INSERT INTO categories (name, slug) VALUES ('Console de jocuri', 'game-consoles');

INSERT INTO category_attributes (category_id, name, code, data_type, required)
SELECT c.id, a.name, a.code, a.kind, true
FROM categories c CROSS JOIN (VALUES
    ('Model și ediție', 'console_model', 'TEXT'),
    ('Stare', 'console_condition', 'TEXT'),
    ('Controllere incluse', 'controller_count', 'NUMBER'),
    ('Ambalaj original', 'original_packaging', 'BOOLEAN')
) AS a(name, code, kind)
WHERE c.slug = 'game-consoles';
