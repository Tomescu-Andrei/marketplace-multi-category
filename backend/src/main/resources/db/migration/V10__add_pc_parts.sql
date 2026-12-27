INSERT INTO categories (name, slug) VALUES
    ('Plăci video', 'graphics-cards'),
    ('Monitoare', 'monitors'),
    ('Memorie RAM', 'ram');

INSERT INTO category_attributes (category_id, name, code, data_type, required)
SELECT c.id, a.label, a.code, a.kind, true
FROM categories c
JOIN (VALUES
    (NULL, 'Marcă', 'brand', 'TEXT', 1),
    ('graphics-cards', 'Model GPU și memorie video', 'gpu_model', 'TEXT', 2),
    ('monitors', 'Diagonală (inci)', 'screen_inches', 'NUMBER', 2),
    ('monitors', 'Rezoluție orizontală (px)', 'width_px', 'NUMBER', 3),
    ('monitors', 'Rezoluție verticală (px)', 'height_px', 'NUMBER', 4),
    ('monitors', 'Rată de reîmprospătare (Hz)', 'refresh_hz', 'NUMBER', 5),
    ('monitors', 'Tip panou', 'panel_type', 'TEXT', 6),
    ('ram', 'Generație DDR', 'ddr_type', 'TEXT', 2),
    ('ram', 'Număr de module', 'modules', 'NUMBER', 3),
    ('ram', 'Capacitate per modul (GB)', 'module_gb', 'NUMBER', 4),
    ('ram', 'Viteză (MT/s)', 'speed_mts', 'NUMBER', 5),
    (NULL, 'Stare', 'part_condition', 'TEXT', 7)
) AS a(slug, label, code, kind, position) ON a.slug IS NULL OR a.slug = c.slug
WHERE c.slug IN ('graphics-cards', 'monitors', 'ram')
ORDER BY c.id, a.position;
