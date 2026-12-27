INSERT INTO categories (name, slug) VALUES
    ('Procesoare', 'processors'),
    ('Plăci de bază', 'motherboards'),
    ('SSD-uri', 'ssds');

INSERT INTO category_attributes (category_id, name, code, data_type, required)
SELECT c.id, a.label, a.code, a.kind, true
FROM categories c
JOIN (VALUES
    (NULL, 'Marcă', 'brand', 'TEXT', 1),
    (NULL, 'Model exact', 'part_model', 'TEXT', 2),
    ('processors', 'Microarhitectură', 'microarchitecture', 'TEXT', 3),
    ('processors', 'Număr de nuclee', 'core_count', 'NUMBER', 4),
    ('processors', 'Frecvență de bază (GHz)', 'base_clock_ghz', 'NUMBER', 5),
    ('processors', 'TDP (W)', 'tdp_w', 'NUMBER', 6),
    ('motherboards', 'Socket', 'socket', 'TEXT', 3),
    ('motherboards', 'Chipset', 'chipset', 'TEXT', 4),
    ('motherboards', 'Format placă de bază', 'board_format', 'TEXT', 5),
    ('motherboards', 'Sloturi RAM', 'memory_slots', 'NUMBER', 6),
    ('motherboards', 'Memorie RAM maximă (GB)', 'max_memory_gb', 'NUMBER', 7),
    ('ssds', 'Capacitate (GB)', 'capacity_gb', 'NUMBER', 3),
    ('ssds', 'Format SSD', 'drive_format', 'TEXT', 4),
    ('ssds', 'Interfață SSD', 'drive_interface', 'TEXT', 5),
    (NULL, 'Stare', 'part_condition', 'TEXT', 8)
) AS a(slug, label, code, kind, position) ON a.slug IS NULL OR a.slug = c.slug
WHERE c.slug IN ('processors', 'motherboards', 'ssds')
ORDER BY c.id, a.position;
