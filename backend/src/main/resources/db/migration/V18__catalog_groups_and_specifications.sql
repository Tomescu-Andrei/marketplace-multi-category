-- Two levels. Existing products keep their category IDs, attribute codes and histories.
INSERT INTO categories (slug, name) VALUES
    ('mobile', 'Telefoane și gadgeturi'),
    ('computers', 'Calculatoare și laptopuri'),
    ('components', 'Componente PC'),
    ('peripherals', 'Periferice'),
    ('gaming', 'Gaming'),
    ('photo-video', 'Foto și video'),
    ('audio-tv', 'Audio și TV'),
    ('appliances', 'Electrocasnice'),
    ('education', 'Cărți și educație'),
    ('sports', 'Sport și mobilitate'),
    ('music', 'Instrumente muzicale'),
    ('fashion', 'Modă și accesorii');

UPDATE categories c SET parent_id = p.id, name = COALESCE(m.label, c.name)
FROM (VALUES
    ('electronics', 'mobile', 'Alte electronice'),
    ('books', 'education', 'Cărți'),
    ('game-consoles', 'gaming', NULL),
    ('graphics-cards', 'components', NULL),
    ('monitors', 'peripherals', NULL),
    ('ram', 'components', NULL),
    ('processors', 'components', NULL),
    ('motherboards', 'components', NULL),
    ('ssds', 'components', NULL)
) AS m(slug, parent_slug, label)
JOIN categories p ON p.slug = m.parent_slug
WHERE c.slug = m.slug;

UPDATE category_attributes a SET name = m.label
FROM (VALUES ('brand', 'Marcă'), ('year', 'An fabricație'),
             ('original_packaging', 'Ambalaj original'), ('author', 'Autor')) AS m(code, label)
WHERE a.code = m.code AND a.category_id IN (SELECT id FROM categories WHERE slug IN ('electronics', 'books'));
INSERT INTO category_attributes (category_id, name, code, data_type)
SELECT id, 'Gen sau domeniu', 'book_genre', 'TEXT' FROM categories WHERE slug = 'books';

-- HDDs share the existing drive model contract, augmented with spindle speed.
INSERT INTO categories (parent_id, slug, name)
SELECT id, 'hdds', 'HDD-uri' FROM categories WHERE slug = 'components';
INSERT INTO category_attributes (category_id, name, code, data_type, required)
SELECT hdd.id, replace(a.name, 'SSD', 'HDD'), a.code, a.data_type, a.required
FROM categories hdd CROSS JOIN category_attributes a
JOIN categories ssd ON ssd.id = a.category_id
WHERE hdd.slug = 'hdds' AND ssd.slug = 'ssds'
ORDER BY a.id;
INSERT INTO category_attributes (category_id, name, code, data_type, required)
SELECT id, 'Turație (rpm)', 'rpm', 'NUMBER', true FROM categories WHERE slug = 'hdds';

-- A model name is mandatory only for products routinely sold by model.
CREATE TEMPORARY TABLE new_products (
    parent_slug TEXT NOT NULL, slug TEXT PRIMARY KEY, label TEXT NOT NULL,
    require_model BOOLEAN NOT NULL, specs TEXT NOT NULL
) ON COMMIT DROP;

INSERT INTO new_products VALUES
    ('mobile', 'smartphones', 'Smartphone-uri', true, 'ram_gb storage_gb battery_health os supports_4g supports_5g battery_mah screen_size_cm rear_camera_mp front_camera_mp weight_grams days_used'),
    ('mobile', 'tablets', 'Tablete', true, 'ram_gb storage_gb battery_health os supports_4g supports_5g battery_mah screen_size_cm rear_camera_mp front_camera_mp weight_grams days_used'),
    ('mobile', 'smartwatches', 'Ceasuri inteligente', true, 'os case_mm battery_health gps waterproof'),
    ('mobile', 'fitness-bands', 'Brățări fitness', true, 'gps waterproof battery_days'),
    ('mobile', 'mobile-accessories', 'Accesorii pentru telefoane', false, 'product_type compatible_with connector'),

    ('computers', 'laptops', 'Laptopuri', true, 'cpu gpu ram_gb storage_gb storage_type screen_inches touchscreen battery_health'),
    ('computers', 'desktops', 'PC-uri desktop', false, 'cpu gpu ram_gb storage_gb storage_type'),
    ('computers', 'gaming-pcs', 'PC-uri gaming', false, 'cpu gpu ram_gb storage_gb storage_type power_w'),
    ('computers', 'all-in-one', 'PC-uri All-in-One', true, 'cpu gpu ram_gb storage_gb storage_type screen_inches touchscreen'),
    ('computers', 'mini-pcs', 'Mini PC-uri', true, 'cpu gpu ram_gb storage_gb storage_type'),

    ('components', 'power-supplies', 'Surse de alimentare', true, 'power_w certification modular'),
    ('components', 'pc-cases', 'Carcase PC', true, 'case_format compatible_with fan_count'),
    ('components', 'cooling', 'Sisteme de răcire', true, 'product_type compatible_with fan_count cooler_mm'),

    ('peripherals', 'keyboards', 'Tastaturi', true, 'layout switch_type wireless'),
    ('peripherals', 'mice', 'Mouse-uri', true, 'dpi wireless weight_grams'),
    ('peripherals', 'headphones', 'Căști', true, 'product_type wireless noise_cancelling'),
    ('peripherals', 'webcams', 'Camere web', true, 'resolution fps microphone'),
    ('peripherals', 'printers', 'Imprimante', true, 'technology color_print duplex'),

    ('gaming', 'video-games', 'Jocuri video', false, 'platform genre format'),
    ('gaming', 'controllers', 'Controllere', true, 'platform wireless'),
    ('gaming', 'simulators', 'Simulatoare de joc', false, 'product_type platform force_feedback'),
    ('gaming', 'vr', 'Ochelari și accesorii VR', true, 'platform resolution wireless'),

    ('photo-video', 'dslr', 'Camere DSLR', true, 'sensor megapixels shutter_count mount'),
    ('photo-video', 'mirrorless', 'Camere mirrorless', true, 'sensor megapixels shutter_count mount'),
    ('photo-video', 'lenses', 'Obiective foto', true, 'mount focal_length aperture stabilization'),
    ('photo-video', 'camcorders', 'Camere video', true, 'resolution fps stabilization'),
    ('photo-video', 'drones', 'Drone', true, 'resolution flight_minutes weight_grams gps'),

    ('audio-tv', 'televisions', 'Televizoare', true, 'screen_inches resolution panel_type refresh_hz smart_tv'),
    ('audio-tv', 'speakers', 'Boxe', true, 'power_w wireless waterproof'),
    ('audio-tv', 'soundbars', 'Soundbar-uri', true, 'power_w wireless channels'),
    ('audio-tv', 'amplifiers', 'Amplificatoare', true, 'power_w channels'),
    ('audio-tv', 'projectors', 'Proiectoare', true, 'resolution lumens technology'),

    ('appliances', 'refrigerators', 'Frigidere', true, 'volume_l energy_class no_frost'),
    ('appliances', 'washing-machines', 'Mașini de spălat', true, 'capacity_kg rpm energy_class dryer'),
    ('appliances', 'vacuum-cleaners', 'Aspiratoare', true, 'product_type power_w wireless'),
    ('appliances', 'coffee-machines', 'Espressoare', true, 'product_type pressure_bar grinder'),
    ('appliances', 'air-conditioners', 'Aparate de aer condiționat', true, 'btu energy_class inverter'),

    ('education', 'e-readers', 'Cititoare de cărți electronice', true, 'screen_inches storage_gb backlight'),
    ('education', 'study-materials', 'Materiale didactice', false, 'subject level language'),

    ('sports', 'bicycles', 'Biciclete', false, 'product_type frame_size frame_material wheel_inches brakes'),
    ('sports', 'electric-scooters', 'Trotinete electrice', true, 'power_w range_km battery_health wheel_inches'),
    ('sports', 'electric-bicycles', 'Biciclete electrice', true, 'power_w range_km battery_health frame_size frame_material wheel_inches brakes'),
    ('sports', 'fitness-equipment', 'Echipamente fitness', false, 'product_type capacity_kg'),

    ('music', 'guitars', 'Chitare', false, 'product_type string_count left_handed'),
    ('music', 'musical-keyboards', 'Clape și piane', false, 'product_type key_count weighted_keys'),
    ('music', 'drums', 'Tobe și percuție', false, 'product_type piece_count'),
    ('music', 'studio-equipment', 'Echipamente de studio', false, 'product_type connector channels'),

    ('fashion', 'clothing', 'Îmbrăcăminte', false, 'product_type size color material'),
    ('fashion', 'footwear', 'Încălțăminte', false, 'product_type shoe_size color material'),
    ('fashion', 'bags', 'Genți', false, 'product_type color material'),
    ('fashion', 'watches', 'Ceasuri de mână', false, 'movement case_mm material waterproof');

INSERT INTO categories (parent_id, slug, name)
SELECT p.id, n.slug, n.label FROM new_products n
JOIN categories p ON p.slug = n.parent_slug
ORDER BY p.id, n.slug;

-- Share labels and types across product definitions. Unknown codes fail migration.
CREATE TEMPORARY TABLE spec_labels (
    code TEXT PRIMARY KEY, label TEXT NOT NULL, kind TEXT NOT NULL
) ON COMMIT DROP;

INSERT INTO spec_labels VALUES
    ('brand', 'Marcă', 'TEXT'),
    ('model', 'Model', 'TEXT'),
    ('item_condition', 'Stare', 'TEXT'),
    ('year', 'An fabricație', 'NUMBER'),
    ('age_months', 'Vechime (luni)', 'NUMBER'),
    ('warranty_months', 'Garanție rămasă (luni)', 'NUMBER'),
    ('product_type', 'Tip produs', 'TEXT'),
    ('compatible_with', 'Compatibilitate', 'TEXT'),
    ('connector', 'Conector', 'TEXT'),
    ('ram_gb', 'Memorie RAM (GB)', 'NUMBER'),
    ('storage_gb', 'Stocare (GB)', 'NUMBER'),
    ('battery_health', 'Sănătate baterie (%)', 'NUMBER'),
    ('os', 'Sistem de operare', 'TEXT'),
    ('supports_4g', 'Suport 4G', 'BOOLEAN'),
    ('supports_5g', 'Suport 5G', 'BOOLEAN'),
    ('battery_mah', 'Baterie (mAh)', 'NUMBER'),
    ('screen_size_cm', 'Diagonală (cm)', 'NUMBER'),
    ('rear_camera_mp', 'Cameră principală (MP)', 'NUMBER'),
    ('front_camera_mp', 'Cameră frontală (MP)', 'NUMBER'),
    ('weight_grams', 'Greutate (g)', 'NUMBER'),
    ('days_used', 'Zile de utilizare', 'NUMBER'),
    ('case_mm', 'Diametru carcasă (mm)', 'NUMBER'),
    ('gps', 'GPS', 'BOOLEAN'),
    ('waterproof', 'Rezistență la apă', 'BOOLEAN'),
    ('battery_days', 'Autonomie (zile)', 'NUMBER'),
    ('cpu', 'Procesor', 'TEXT'),
    ('gpu', 'Placă video', 'TEXT'),
    ('storage_type', 'Tip stocare', 'TEXT'),
    ('screen_inches', 'Diagonală (inci)', 'NUMBER'),
    ('touchscreen', 'Ecran tactil', 'BOOLEAN'),
    ('capacity_gb', 'Capacitate (GB)', 'NUMBER'),
    ('rpm', 'Turație (rpm)', 'NUMBER'),
    ('power_w', 'Putere (W)', 'NUMBER'),
    ('certification', 'Certificare', 'TEXT'),
    ('modular', 'Sursă modulară', 'BOOLEAN'),
    ('case_format', 'Format carcasă', 'TEXT'),
    ('fan_count', 'Număr ventilatoare', 'NUMBER'),
    ('cooler_mm', 'Dimensiune (mm)', 'NUMBER'),
    ('layout', 'Aranjament taste', 'TEXT'),
    ('switch_type', 'Tip comutator', 'TEXT'),
    ('wireless', 'Fără fir', 'BOOLEAN'),
    ('dpi', 'Sensibilitate (DPI)', 'NUMBER'),
    ('noise_cancelling', 'Anulare activă a zgomotului', 'BOOLEAN'),
    ('resolution', 'Rezoluție', 'TEXT'),
    ('fps', 'Cadre pe secundă', 'NUMBER'),
    ('microphone', 'Microfon inclus', 'BOOLEAN'),
    ('technology', 'Tehnologie', 'TEXT'),
    ('color_print', 'Imprimare color', 'BOOLEAN'),
    ('duplex', 'Imprimare față-verso', 'BOOLEAN'),
    ('platform', 'Platformă', 'TEXT'),
    ('genre', 'Gen', 'TEXT'),
    ('format', 'Format', 'TEXT'),
    ('force_feedback', 'Feedback de forță', 'BOOLEAN'),
    ('sensor', 'Format senzor', 'TEXT'),
    ('megapixels', 'Rezoluție (MP)', 'NUMBER'),
    ('shutter_count', 'Număr declanșări', 'NUMBER'),
    ('mount', 'Montură', 'TEXT'),
    ('focal_length', 'Distanță focală (mm)', 'TEXT'),
    ('aperture', 'Diafragmă maximă', 'TEXT'),
    ('stabilization', 'Stabilizare', 'BOOLEAN'),
    ('flight_minutes', 'Autonomie de zbor (minute)', 'NUMBER'),
    ('panel_type', 'Tip panou', 'TEXT'),
    ('refresh_hz', 'Rată de reîmprospătare (Hz)', 'NUMBER'),
    ('smart_tv', 'Smart TV', 'BOOLEAN'),
    ('channels', 'Configurație canale', 'TEXT'),
    ('lumens', 'Luminozitate (lumeni)', 'NUMBER'),
    ('volume_l', 'Volum (litri)', 'NUMBER'),
    ('energy_class', 'Clasă energetică', 'TEXT'),
    ('no_frost', 'No Frost', 'BOOLEAN'),
    ('capacity_kg', 'Sarcină maximă (kg)', 'NUMBER'),
    ('dryer', 'Uscător integrat', 'BOOLEAN'),
    ('pressure_bar', 'Presiune (bar)', 'NUMBER'),
    ('grinder', 'Râșniță integrată', 'BOOLEAN'),
    ('btu', 'Capacitate (BTU/h)', 'NUMBER'),
    ('inverter', 'Inverter', 'BOOLEAN'),
    ('backlight', 'Iluminare', 'BOOLEAN'),
    ('subject', 'Disciplină', 'TEXT'),
    ('level', 'Nivel de studiu', 'TEXT'),
    ('language', 'Limba', 'TEXT'),
    ('frame_size', 'Mărime cadru', 'TEXT'),
    ('frame_material', 'Material cadru', 'TEXT'),
    ('wheel_inches', 'Diametru roți (inci)', 'NUMBER'),
    ('brakes', 'Tip frâne', 'TEXT'),
    ('range_km', 'Autonomie (km)', 'NUMBER'),
    ('string_count', 'Număr corzi', 'NUMBER'),
    ('left_handed', 'Pentru stângaci', 'BOOLEAN'),
    ('key_count', 'Număr clape', 'NUMBER'),
    ('weighted_keys', 'Clape grele', 'BOOLEAN'),
    ('piece_count', 'Număr piese', 'NUMBER'),
    ('size', 'Mărime', 'TEXT'),
    ('shoe_size', 'Mărime EU', 'NUMBER'),
    ('color', 'Culoare', 'TEXT'),
    ('material', 'Material', 'TEXT'),
    ('movement', 'Tip mecanism', 'TEXT');

INSERT INTO category_attributes (category_id, name, code, data_type, required)
SELECT c.id, s.label, f.code, s.kind,
       f.code = 'item_condition' OR (n.require_model AND f.code IN ('brand', 'model'))
FROM new_products n
JOIN categories c ON c.slug = n.slug
CROSS JOIN LATERAL unnest(string_to_array(
    'brand model item_condition year age_months warranty_months ' || n.specs, ' '
)) WITH ORDINALITY AS f(code, pos)
LEFT JOIN spec_labels s ON s.code = f.code
ORDER BY c.id, f.pos;

-- Group filters are limited to specifications shared by every child with the same type.
INSERT INTO category_attributes (category_id, name, code, data_type)
SELECT c.parent_id, min(a.name), a.code, a.data_type
FROM categories c
JOIN category_attributes a ON a.category_id = c.id
WHERE c.parent_id IS NOT NULL
GROUP BY c.parent_id, a.code, a.data_type
HAVING count(*) = (SELECT count(*) FROM categories child WHERE child.parent_id = c.parent_id)
ORDER BY c.parent_id, min(a.id);
