# marketplace-multi-category

Multi-category marketplace for the Research Industry Projects course.
M1 is verified. M2 provides registration, session login/logout, public listing pages
and authenticated publishing through the React interface. Sellers can edit and
delete their own listings, and visitors can filter the paginated catalog by category.
M3 adds scheduled auctions, concurrent bid validation, bid history and live updates.
The [auction detail page](docs/auctions.md) counts down to opening and closing,
reconnects after a WebSocket interruption and lets the seller cancel before opening.

## Product groups and estimates in lei

Flyway V18 adds a [two-level catalog](docs/catalog.md) with 12 groups and 61
product categories. Existing listings retain their IDs. For a new phone use
**Telefoane și gadgeturi → Smartphone-uri**. Enter the title, brand, model,
condition and optional specs, then select **Calculează din date locale**.
The [local estimator](docs/trading.md#local-estimates) distinguishes comparable
sales, adjusted component sales and asking prices. A seller can apply the
result explicitly. A missing result means there is insufficient local evidence.

V19 adds [AI evaluation](docs/trading.md#ai-dashboard) under **Contul meu**
for authorized accounts. It separates prospective results in RON from
[offline model comparisons](docs/ml-expansion.md), including XGBoost for RAM,
model-name features for processors and SSDs, and HDD estimates.

## Homepage and seller dashboard

The homepage at `/` links searches and category filters to the catalog.
`GET /api/v1/home` returns the active listing count per category, up to four
open auctions ranked by public bids and then time left, and up to eight
recent listings. The page polls every 30 seconds. Countdown timers tick every
second. Recommendations are fetched separately for signed-in accounts.

Open **Panoul meu** at `/dashboard` to see personal favorites, unread messages
and ongoing auctions you participated in. The private
`GET /api/v1/dashboard?days=30&offset=0` uses only the signed-in account.
Select 7, 30 or 90 days to inspect daily views and sales, including today in
Europe/Bucharest. The interactive chart supports pointer, touch and arrow keys.
Sales totals use recorded sale amounts and winning bids, grouped by currency.
The dashboard lists eight products per page, sorted by views in the selected
period. Active listings and saves are current counts. The table shows current
saves, all conversations, public bids and the closing price when available.

## Trading and local estimates

Start the updated backend so Flyway applies V16. The catalog shows active offers.
Open a listing to visit the seller profile or send a private message. **Mesaje**
groups conversations by listing and buyer. Under **Anunțurile mele** a seller
can confirm a fixed-price sale and enter the actual closing price.
**Pentru tine** suggests unseen items from favorites and viewing history.

Auction details include a private automatic bidding limit, an interactive
price chart and automatic extensions for last-minute bids.
See [bidding rules](docs/auctions.md), [trading and local models](docs/trading.md)
and the [evaluation query](docs/trading.md#prospective-evaluation).

## Discovery and viewing history

Select a category to show its filters. Use attribute codes returned by
`GET /api/v1/categories/{id}` alongside search, price and pagination options.
For example, `GET /api/v1/listings?categoryId=1&spec.brand=Lenovo&minSpec.year=2020&maxSpec.year=2024`
matches both endpoint years. Use `spec.CODE` for text, true/false or an exact
number. Text uses case-insensitive substring matching except for exact condition
and normalized ISBN values. Missing attributes do not match a supplied filter.

`GET /api/v1/listings/{id}/similar` returns up to four recommendations by
default (limit 1–12), each with a listing and matching attribute codes. It ranks
up to 500 other active listings from the same category, prioritizing matching
identifiers and then recency when selecting candidates. Weighted TF-IDF cosine
similarity uses title words and product attributes. No viewing history is needed.

For signed-in users, **Istoric vizualizări** (`/istoric`) keeps the 100 most
recent distinct listings. Opening a detail page records a visit via
`PUT /api/v1/history/{listingId}`. Use `GET /api/v1/history?limit=20&offset=0`
to read your own history and DELETE on the item or collection to remove one
entry or clear the list. Writes require the session CSRF token. Restart the
backend with the updated code to apply Flyway V15.

## Price estimation

[Previews before publication](docs/valuation-previews.md) cover books, consoles,
electronics and PC components. For supported PC models, expand **Cum s-a calculat
reperul AI?** to see how individual specifications contribute to the catalog price.
See the [PC evaluation](docs/pc-parts.md#xgboost-and-java-inference) and
[phone and laptop latency](docs/device-latency.md) for measurements and reproduction.

M4 exposes `POST /api/v1/valuations/handheld` for signed-in users. Send the session
cookie and current `X-CSRF-TOKEN` header as for listing creation. Example JSON:

```json
{"deviceBrand":"Honor","os":"Android","screenSizeCm":15.32,"supports4g":true,
 "supports5g":false,"rearCameraMp":13,"frontCameraMp":8,"storageGb":64,"ramGb":4,
 "batteryMah":5000,"weightGrams":185,"releaseYear":2020,"daysUsed":344,
 "normalizedNewPrice":4.770176021}
```

The response contains `modelVersion` (`handheld-v1`) and `normalizedUsedPrice`
(approximately 4.485116 for this example). Brand and OS use dataset spelling.
Brand, OS and both connectivity flags are required. Omit unknown numeric
attributes to use training medians. Supply the reference new price only when
available on the dataset scale. The result uses that study's normalized used-price
scale. See the [research proposal](docs/research-proposal.md) for evaluation and units.

## Refurbished laptop estimates

Refurbished laptops also have an authenticated valuation endpoint,
`POST /api/v1/valuations/laptop`, using the same session and CSRF header.
Example body:

```json
{"brand":"Lenovo","model":"IdeaPad","cpu":"Intel Core i7","ramGb":16,"storageGb":512,
 "storageType":"SSD","screenInches":15.6,"touchscreen":false}
```

The estimate is approximately 953.71 on the Spanish retailer dataset's
`Final Price` scale. GPU and storage type may be omitted. The model learns
listed prices for refurbished offers. Its source CSV has no currency column.
To reproduce the model run `python research/train_laptops.py PATH_TO_CSV` with
NumPy and the [pinned CSV](https://huggingface.co/datasets/Santhoshwar2204/laptop/blob/2314c09742220d7376a4895eedb22eceb75c1188/laptops.csv).
The [experiment report](research/laptop-experiment.json) includes the source checksum,
exclusions and results on held-out configurations.

## Book details from Open Library

Sign in, create or edit a listing under **Books**, enter an ISBN-10 or ISBN-13
(for example `978-973-50-5059-7`) and select **Caută cartea** or press Enter.
Check the suggested title, author, publisher, publication year, language and
page count against your copy. You can edit any suggestion. The form preserves
saved and manually entered values. Clear a field and search again to refill it.
Changing the ISBN clears unedited suggestions. Enter the condition, description,
price or auction terms and any photos yourself.

The authenticated `GET /api/v1/products/books/{isbn}` normalizes the ISBN to
ISBN-13 and checks the edition identifiers returned by the
[Open Library Search API](https://openlibrary.org/dev/docs/api/search).
The author comes from the work. The title and other edition-specific fields
come from the matching edition. A second request to the
[edition endpoint](https://openlibrary.org/dev/docs/api/books) supplies the page
count when available. Missing fields are null. A failed page count request
leaves the other suggestions available.

- A successful response contains `isbn`, `title`, `author`, `publisher`,
  `publicationYear`, `language` and `pageCount`.
- Invalid checksums return 400, unauthenticated requests 401, missing editions
  404 and unavailable or rate-limited lookups 503. Some Romanian editions are
  absent. You can always publish manually with a valid ISBN or leave it blank.
- Listing writes never call Open Library. Migration V12 adds the optional
  `publisher`, `publication_year`, `language` and `page_count` attributes to
  the existing category. Local price comparisons still use ISBN and condition.

No API key is needed. For regular use set `OPEN_LIBRARY_CONTACT` to a contact
email in the backend environment or Compose `.env`. It is sent in the
User-Agent per the [usage guidelines](https://openlibrary.org/developers/api).
Each backend instance limits outbound calls to one per second, with a two-second
connection timeout and a three-second read timeout per call. The in-memory
cache holds up to 500 ISBNs for one hour per match or five minutes per miss.
Coordinate rate limits across instances before scaling out.

## PC hardware estimates

Publish a listing under **Plăci video**, **Monitoare**, **Memorie RAM**,
**Procesoare**, **Plăci de bază**, **SSD-uri** or **HDD-uri**.
The form suggests values supported by the model. For example, use Sapphire,
RX 9060 XT 16 GB and Bună. On the listing page, sign in and open
**Estimare AI și prețuri locale**. The example returns a historical catalog
estimate of 421.15 USD even on an empty marketplace.

You can also get the estimate before saving. Search for a model under **Caută
modelul în catalog** (try `7800X3D`). Select a result to replace the technical
specifications, then check the values and enter the condition. Age in months is
optional. Click **Estimează înainte de publicare**. Change the asking price to
see how it compares with the local interval. **Folosește prețul median** copies
the local median to the fixed-price field. Publishing remains a separate action.

The authenticated `GET /api/v1/products/pc-parts/{slug}?q=...` returns up to ten
catalog variants. `POST /api/v1/valuations/pc-part/preview` expects the current
CSRF header and JSON containing `categoryId`, `currency` and `attributes`. Include
`listingId` when editing to exclude the listing. The endpoint neither persists
the draft nor requires a price, title or description.

For processors, motherboards, HDDs and SSDs, enter the exact model without the brand.
Local comparisons use this name. The catalog models for processors and SSDs also
use terms in the name. Try these examples with condition **Bună**.

| Category | Brand and model | Specifications | Catalog estimate |
|---|---|---|---:|
| Procesoare | AMD · Ryzen 7 7800X3D | Zen 4, 8 cores, 4.2 GHz base, 120 W | 275.95 USD |
| Plăci de bază | Asus · PRIME B550M-A WIFI II | AM4, B550, Micro ATX, 4 slots, 128 GB max | 178.00 USD |
| SSD-uri | Crucial · P3 Plus | 2000 GB, M.2-2280, M.2 PCIe 4.0 X4 | 106.34 USD |
| HDD-uri | Western Digital · Caviar Black | 2000 GB, 3.5, SATA 6.0 Gb/s, 7200 rpm | 123.41 USD |

`POST /api/v1/valuations/pc-part/{listingId}` uses the session and CSRF header
with no request body. It returns two independent results.

- `catalogUsd` is a historical [PCPartPicker dataset](https://github.com/docyx/pc-part-dataset)
  prediction in USD. It ignores wear and the seller's asking price. Unsupported
  configurations return null. The RON equivalent uses the [ECB reference rates
  for 23 July 2025](https://eur-lex.europa.eu/eli/C/2025/3656/oj/eng/pdf).
  The historical RON interval reflects the model's validation errors.
- `localMedian` is the median asking price in the listing's `currency` from the
  five most recent other active fixed-price listings with matching category,
  brand, specifications, condition and currency. It is null below three matches.
  `comparableCount` counts the matches used, capped at five. An optional
  `age_months` restricts the sample to known ages within six months. The interval
  between `localLow` and `localHigh` is the middle half of observed asking prices.
  Additional medians compare condition and age when enough matching offers exist.

See the [training and evaluation notes](docs/pc-parts.md) for reproduction,
coverage and the limits of these estimates.

## Console estimates

Game console listings support fixed prices and auctions. Select **Console de jocuri**
when publishing, enter the edition, condition, controller count and packaging, then
open **Estimare de preț** on the listing. The authenticated endpoint
`POST /api/v1/valuations/console/{listingId}` estimates local asking prices from
up to five nearest active fixed-price listings of the same model, condition and
currency, excluding the subject listing. It requires three comparable listings.
With fewer examples, supported working models show a dated US loose-console guide
in USD; unsupported cases return insufficient data. Local accuracy has yet to be
evaluated on completed sales.

Guide sources (7 December 2026): [PS5](https://www.pricecharting.com/console/playstation-5?genre-name=systems),
[Xbox](https://www.pricecharting.com/search-products?q=console&type=prices) and
[Switch](https://www.pricecharting.com/console/nintendo-switch?genre-name=systems).

## Favorites, personal auctions and notifications

Sign in and open the links in the marketplace header or account page.

- **Favorite** (`/favorite`) shows saved listings, newest save first. Use the
  heart on a listing card or on its detail page to add or remove a favorite.
- **Licitațiile mele** (`/licitatii`) groups auctions you published or bid on.
  Filter by role, compare your best bid with the current price, expand your bid
  history or open the listing. Live and scheduled auctions appear before past ones.
- **Notificări** (`/notificari`) records when another bidder takes the lead
  and when you win. Read individual alerts or mark the whole inbox as read.
  The unread badge, open inbox and personal auction list refresh every 20 seconds
  while the tab is visible and when you return to it. The listing detail page
  continues to use WebSocket updates.

These features use the existing session and PostgreSQL. Rebuild the containers
after updating the code so Flyway applies V14. See the [API and demo](docs/auctions.md#personal-activity).

## Run everything in Docker

Requirements: Docker Desktop with Linux containers and Compose v2. No host Java,
Maven or Python is needed. From the repository root:

```powershell
docker compose up -d --build --wait
```

- [React application](http://localhost:8082): browse listings, sign in and publish an ad.
- [Swagger UI](http://localhost:8081/swagger-ui.html)
- [OpenAPI JSON](http://localhost:8081/v3/api-docs)
- [Health](http://localhost:8081/actuator/health)
- PostgreSQL: `localhost:15432`, database/user `marketplace`, local password `marketplace_local`.

The React app uses JavaScript, Vite and Tailwind CSS, served by an unprivileged
Nginx container. Its `/api/` proxy sends requests to the backend on the Compose network.
Cookies and CSRF use the same browser origin; credentials are not stored in localStorage.
Deep links such as `/register` and `/cont` work on direct navigation and reload.

Backend and database communicate through `postgres:5432` internally. PostgreSQL
keeps its data in a named volume. Flyway migrates automatically at startup. The
backend runs as a non-root user and has a database-aware health check.

```powershell
docker compose ps
docker compose logs --tail 100 backend
docker compose exec postgres psql -U marketplace -d marketplace -c "\dt"
docker compose down
```

Stopping/recreating containers preserves data. Rebuild after code changes.
Optionally copy `.env.example` to `.env` to override `FRONTEND_PORT`, `BACKEND_PORT`, `POSTGRES_PORT`
and `DB_PASSWORD`. A changed variable does not change an existing database user's password.

## Tests and repeatable demonstration

```powershell
docker compose --profile tools run --build --rm verify
docker compose --profile tools run --build --rm frontend-verify
docker compose --profile tools run --rm demo
```

`verify` performs a clean Maven build and PostgreSQL integration tests inside Docker.
`frontend-verify` builds the React app and runs its API client and component tests.
It uses the Docker socket for disposable Testcontainers instances. Reports and
generated files appear in ignored `backend/target/`. The Maven cache uses a named
volume. `host.docker.internal` connects the verifier to mapped test ports.

`demo` checks Swagger, health, registration/login, listing creation and retrieval,
validation errors and logout over real HTTP. **It leaves a demo account and listing
in the development database.** Each run uses a unique email.

The application image build uses its own temporary PostgreSQL inside the build stage
for Flyway/jOOQ generation, without a Docker socket or external database. It packages
with tests skipped; run `verify` separately. Only the resulting JAR is copied into
the JRE runtime, which contains no Maven or PostgreSQL and has no Docker socket.

## Swagger authentication flow

For the normal user flow, open the [React application](http://localhost:8082).
Register a new account, log in and use the account page to log out. The interface
fetches CSRF tokens automatically and restores an existing session on page reload.

Public category/listing GETs need no login. For creating listings:

1. GET `/api/v1/auth/csrf` and copy the returned token.
2. POST `/api/v1/auth/register` using that token in `X-CSRF-TOKEN`, a unique username, your email,
   displayName and a password of 12+ characters, at most 72 UTF-8 bytes.
3. POST `/api/v1/auth/login` using the same token, `identifier` (username or e-mail) and password.
4. GET `/api/v1/auth/csrf` again: login rotates the session and invalidates the old token.
5. POST `/api/v1/listings` with the renewed token and the supplied request example.
6. GET `/api/v1/auth/me` shows the account. POST `/api/v1/auth/logout` with the current token ends the session.

Username and email login are case-insensitive. In the current development database,
the manually created test account accepts `admin` or `admin@marketplace.test` with
its existing test password. This test account is not automatically seeded into new databases.

The browser manages the HttpOnly session cookie. Registration does not log in
automatically. Legacy M1 seed users have no password and cannot log in.
New listing sellers come from the authenticated account, never from client input.
See [authentication](docs/authentication.md) for the full contract.

## API and optional IDE workflow

The five category/listing operations remain under `/api/v1/categories` and
`/api/v1/listings`. Swagger describes all operations, constraints and errors.
FIXED_PRICE requires a positive price with at most two decimal places. AUCTION
uses the [auction lifecycle and bidding API](docs/auctions.md).
Errors include `code` and field details.

Native Java debugging remains available with JDK 21 and Maven 3.9+: start the database
with `docker compose up -d postgres`, then run `mvn spring-boot:run` from `backend/`.
Use `SERVER_PORT` if 8080 is occupied. Native datasource defaults to localhost:15432.
Run `mvn generate-sources` with Docker running and reload `backend/pom.xml` in IntelliJ
if generated types are unresolved. Generated files belong only in
`backend/target/generated-sources/jooq/`, package `com.marketplace.jooq`.

The backend accepts `DB_URL`, `DB_USERNAME` and `DB_PASSWORD` for future external
database hosting. Cloud SQL connectivity and deployment are future work. Local HTTP
session cookies use `secure=false`; set `SESSION_COOKIE_SECURE=true` for HTTPS.
Sessions are currently in memory and end on backend restart; shared/persistent
session storage is needed before deploying multiple instances.

## Documentation

- [Architecture](docs/architecture.md)
- [Database design](docs/database-design.md)
- [Authentication](docs/authentication.md)
- [Frontend](docs/frontend.md): screens, proxy, validation, tests and Docker workflow.
- [Auctions](docs/auctions.md): lifecycle, bidding API, concurrency and WebSocket events.
- [API errors](docs/api-errors.md)
- [Testing and demo](docs/testing.md)
- [M1 verification report](docs/m1-verification.md)
- [Research proposal](docs/research-proposal.md) and [PC model results](docs/pc-parts.md).
- [Instructions and milestones](AGENTS.md)
