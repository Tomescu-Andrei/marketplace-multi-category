# Product groups, specifications and search

Flyway [V18](../backend/src/main/resources/db/migration/V18__catalog_groups_and_specifications.sql)
creates 12 groups and organizes 61 product categories beneath them. The nine
original categories keep their IDs and slugs. No listing, auction or saved
prediction is rewritten. Legacy electronics stay under **Alte electronice**.
A seller can reclassify an editable listing by choosing the appropriate
subcategory and filling in its specifications.

| Group slug | Product categories | Examples |
|---|---:|---|
| mobile | 6 | Smartphones, tablets, fitness bands |
| computers | 5 | Laptops, gaming PCs, desktops |
| components | 9 | HDDs, SSDs, graphics cards, cases |
| peripherals | 6 | Monitors, keyboards, webcams |
| gaming | 5 | Consoles, games, VR |
| photo-video | 5 | Mirrorless cameras, lenses, drones |
| audio-tv | 5 | TVs, soundbars, projectors |
| appliances | 5 | Refrigerators, washing machines, coffee makers |
| education | 3 | Books, e-readers, teaching materials |
| sports | 4 | Bicycles, scooters, fitness equipment |
| music | 4 | Guitars, keyboards, percussion |
| fashion | 4 | Clothing, shoes, watches |

## API contract

1. Read `GET /api/v1/categories`. Groups have a null `parentId`. Each product
   category points to its group. Join by ID regardless of response order.
2. Read `GET /api/v1/categories/{id}` for field labels, codes, data types,
   required flags and suggestions. A group lists only the filters shared by
   every child with the same code and data type. When adding another child
   in a future migration, recompute its group's common definitions.
3. Use a group or a product category in `GET /api/v1/listings?categoryId=...`.
   Filters use `spec.CODE`, `minSpec.CODE` and `maxSpec.CODE`. For example,
   `minSpec.ram_gb=16` works across the entire computers group. Filtering by
   `spec.touchscreen=true` requires a category defining this field, such as
   laptops. The homepage reports active inventory for groups and individual
   subcategories. Sum only one level to avoid counting the same products twice.
4. To create, edit or request a local estimate, use the product category ID.
   The server rejects group IDs, unknown fields and mismatched JSON types.

### Example smartphone

Select the ID for `smartphones` and use this object as the listing's
`attributes` field. The same fields can be passed to a local valuation draft.

```json
{
  "brand": "Samsung",
  "model": "Galaxy S23",
  "item_condition": "Bună",
  "ram_gb": 8,
  "storage_gb": 256,
  "battery_health": 92,
  "year": 2023,
  "age_months": 30,
  "os": "Android",
  "supports_4g": true,
  "supports_5g": true
}
```

New general product categories require `item_condition` with one of
**Nouă**, **Ca nouă**, **Bună**, **Uzată** or **Defectă**. Brand and model
are required for standard devices. Optional numbers include battery health
(0–100 percent) and age or remaining warranty (0–600 whole months). Product
text is trimmed. The original book and console field names stay compatible.
Books add an optional `book_genre` filter while keeping ISBN comparisons across
genres. HDDs share the SSD attribute codes and require integer `rpm` from 1 to 20000.

Technical attributes persist on the listing. Local comparisons stay within one
product category, currency and listing type. Group-level search never combines
different product categories into one valuation sample.

## Verification

With Docker running, execute `mvn -f backend/pom.xml -Dtest=MarketplaceApplicationTests test`.
The PostgreSQL integration tests exercise parent counts, common filters, leaf-only
fields, normalization, publication errors and legacy listings. The Docker demo
also publishes a laptop and finds it through a group-level RAM filter.
