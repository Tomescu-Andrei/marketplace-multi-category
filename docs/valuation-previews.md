# Price previews before publication

Sign in and start a listing or edit an existing fixed-price listing. You can
estimate before supplying the title, description, price or photos. The preview
does not publish, update or start an auction. Changing a relevant input dismisses
the previous estimate. For local estimates, **Folosește prețul estimat** copies
the amount into the fixed-price field only when the currency matches. It never
changes auction terms.

## Local comparison for every product category

Select a product category, enter the title and fill the required attributes.
**Calculează din date locale** compares the draft with other sellers' items
in the same currency. **Folosește reperul local** copies the amount only
when explicitly requested for a fixed-price listing. Editing a specification
invalidates the result. See the [selection rules](trading.md#local-estimates)
for direct, adjusted and asking-price estimates and their data requirements.

## Books and game consoles

The authenticated POST endpoints below accept a JSON body and the current
session's `X-CSRF-TOKEN` header. Fetch category IDs from `GET /api/v1/categories`.
The examples use the original seed IDs. When editing, include `listingId` to
exclude the existing offer from comparable prices.

### Books

`POST /api/v1/valuations/book/preview`

```json
{
  "categoryId": 2,
  "currency": "RON",
  "attributes": {"isbn": "9789735050597", "book_condition": "Bună"}
}
```

ISBN-10 and ISBN-13 identify the same edition after normalization. An author is
required for publication and optional for estimation. The service uses up to
five active fixed-price offers in that currency for the same ISBN. It gives
twice the weight to the same condition as to an adjacent condition, excludes
larger differences and requires at least three offers. The response includes
`status`, `amount`, `currency` and `comparableCount`. An absent ISBN or condition
returns `MISSING_ATTRIBUTES`. An invalid ISBN checksum returns HTTP 400.

### Game consoles

`POST /api/v1/valuations/console/preview`

```json
{
  "categoryId": 3,
  "currency": "RON",
  "attributes": {
    "console_model": "PS5 Disc",
    "console_condition": "Bună",
    "controller_count": 1,
    "original_packaging": false
  }
}
```

The service uses up to five offers for the same model, condition and currency.
Offers with similar controller counts and packaging carry more weight. The
response includes `basis`, `amount`, `currency` and `comparableCount`. With fewer
than three matches, supported working models can return a historical US guide
value in USD (`US_LOOSE_GUIDE`). That reference cannot be copied to the listing
price. Both books and consoles can return `INSUFFICIENT_DATA` with a null amount.
The `LOCAL_ASKING_PRICES` result describes advertised prices. Actual sale prices
may differ.

## Smartphones, tablets and laptops

Select **Smartphone-uri**, **Tablete** or **Laptopuri**. The technical fields
belong to the listing and can be filtered in the catalog. For a local estimate,
complete the title, brand, model and condition. Price comparison uses the
listing currency. RAM and storage help distinguish otherwise similar variants.

The separate expandable research reference uses these same fields before
publication and on saved listings. Handhelds need the operating system and
explicit 4G and 5G choices. Laptop references also need CPU, RAM, storage,
screen size and touchscreen status. These optional inputs improve the product
description even if the seller never requests a model reference. The research
outputs below cannot be copied to the asking price.

## Legacy electronics

For **Alte electronice**, under **Estimare AI înainte de publicare**, select a phone/tablet or refurbished
laptop. Brand and, for handhelds, year are synchronized with the listing form.
Other model inputs are transient. Completing the estimate is optional and its
validation runs independently of publishing.

- Phones and tablets use `POST /api/v1/valuations/handheld`. Choose an operating
  system and specify 4G and 5G support. The model imputes omitted numeric
  inputs with its training medians. The score is on a normalized dataset scale.
- Refurbished laptops use `POST /api/v1/valuations/laptop`. Enter the model
  family, CPU, RAM, storage, screen diagonal and touchscreen availability.
  The prediction follows the PCComponentes listed-price scale. Its currency
  has not been verified.

The form never interprets either model output as RON. See the [API examples](../README.md)
and [PC component previews](pc-parts.md) for other payloads and evaluation details.

## Verification

Run `mvn -f backend/pom.xml -Dtest=ValuationPreviewTests test` with Docker
available to verify read-only comparisons against PostgreSQL. Run
`npm --prefix frontend test -- src/listings/ValuationPreviews.test.jsx` for
draft, edit, currency, stale result and independent submission behavior.
