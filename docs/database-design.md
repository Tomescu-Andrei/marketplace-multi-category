# Initial database and API design

## Schema ownership and generation

Flyway SQL migrations are the schema source of truth. V1 creates the tables,
constraints and indexes; V2 supplies Electronics and Books category definitions.
The default local profile also runs V3 from `db/local`, adding the predefined
M1 seller. Future shared migrations must use version V4 or higher because V3
is reserved for the local seed. Applied migrations must not be edited.

M2's V4 adds nullable users.password_hash and a lower(email) unique index. Existing
M1 users cannot log in because their hash is null; new registration stores BCrypt.

V5 adds a required unique lowercase username with a 3–32 character format check.

V6 stores listing photos in a separate `listing_images` table. The position
orders the gallery, with position zero used as the cover. The listing and its
photos are saved in one transaction. The local PostgreSQL volume persists the
photo bytes, and catalog/detail queries read image positions without loading
the binary data. Production object storage is planned for the cloud milestone.
Backfill preserves account IDs/emails/hashes and uses a safe unique display name
where possible, otherwise user_<id>. Login can distinguish email from username
unambiguously because usernames cannot contain @.

V7 adds `auctions` and `bids`. Auction terms and the current highest price are kept
separately from listings. Bid rows retain an immutable history and reference both
the auction listing and bidder. A row lock on the auction record serializes offers;
the winning user is stored when the lifecycle moves to ENDED. Winning an auction
marks the listing SOLD, while an auction without a qualifying reserve-price bid is
closed without a winner.

Native builds use a temporary PostgreSQL container; Docker image builds supply an
isolated PostgreSQL process inside the build stage. Both run shared Flyway migrations
and generate jOOQ from the migrated schema. Finally blocks/shell traps stop temporary
resources. Build and test containers
use random host ports and do not depend on the Compose development database.
The code generator and runtime use the same Spring Boot-managed jOOQ version.

## Tables

- `categories`: identity, name, unique slug and optional self-referencing parent.
- `category_attributes`: per-category codes with TEXT, NUMBER or BOOLEAN types and
  a required flag; each category/code pair is unique.
- `users`: seller identity, timestamp and nullable legacy/BCrypt password hash.
- `listings`: seller/category foreign keys, descriptive fields, type, money,
  currency, status, attributes and timestamps.
- `auctions`: schedule, starting/reserve prices, increment, lifecycle, current price
  and winner for each auction listing.
- `bids`: bidder, amount and creation timestamp for each accepted offer.

Listing prices use NUMERIC(14,2), mapped to BigDecimal. Database checks prevent
nonpositive prices and fixed-price listings without prices. Timestamps use
TIMESTAMPTZ, mapped to OffsetDateTime. New listings receive ACTIVE status and
creation/update timestamps from PostgreSQL. There is no update API yet; future
update operations must explicitly maintain `updated_at`.

## Category-specific values

The initial implementation stores values in `listings.attributes` as a JSONB
object keyed by category attribute code. A separate `listing_attributes` table
is therefore unnecessary for M1. This keeps reads and inserts simple, avoids
multiple sparse typed value columns, and preserves JSON scalar types.

The trade-off is that PostgreSQL cannot enforce definition/type relationships
through ordinary foreign keys on JSON keys. The service rejects unknown codes,
missing required values and mismatched JSON scalar types before persistence.
Direct SQL writes bypass those checks. Generic database checks still require a
JSON object. Attribute inheritance from parent categories is not implemented;
only the selected category's definitions apply. Catalog filters use bound JSONB
keys validated against those definitions and guard numeric casts with
`jsonb_typeof`. V15 adds a partial category and recency index for active listings.

TEXT values must be nonblank and at most 1000 characters. NUMBER values must be
JSON numbers (limited to 100 characters); BOOLEAN values must be JSON booleans.
Optional attributes may be absent or null. Unknown attributes are rejected even
if null. Requests accept at most 100 attributes.

## Layers and transactions

Controllers receive validated request DTOs and return response DTOs. Services
own business rules and transaction boundaries. Repositories use DSLContext and
generated jOOQ tables/records internally; generated records are never returned
directly by REST controllers. Creation validates the category, its attributes and
the authenticated seller in a single Spring transaction before inserting a listing.

## Personal activity

V14 stores favorites as unique user and listing pairs. Removing a listing also
removes its bookmarks. The catalog checks the current user's favorites in one
batch for the visible page. Public listing responses stay independent of the viewer.

V15 stores each user's last view of each listing in `view_history`. Visits
take a lock on the user row, upsert the timestamp and keep only the newest
100 rows in one transaction. Reopening a listing moves it to the front.
Deleting a listing or account cascades to its history entries. Similar items
use public content. The private personalized feed uses the viewer's saved and
recently opened listings.

Personal auctions come from the seller ID and bids grouped by listing for the
current user. Each inbox entry references the triggering bid and its recipient.
The unique pair of bid ID and event type allows the same bid to displace a
previous leader and later win while preventing duplicate notices for either event.
The bid preserves the amount at the time of the event. An unread entry has no
read timestamp. The unread count uses a partial index by recipient.

## V16 trading

Each conversation belongs to a listing and a buyer. The listing determines
the other participant. Removing an active listing cascades to its messages.
The bid limits table stores private ceilings separately from the public bid log.
Auction extensions, final prices and sale timestamps are transactionally
updated alongside the corresponding state changes. See [local forecasts](trading.md)
for the model snapshots and metrics view.

## V17 seller analytics

`listing_daily_views` stores a counter for each listing and Bucharest calendar
date, without viewer identifiers. Counting starts when V17 is deployed. The
authenticated history write increments the counter only for an active listing
owned by another user. With the user row locked, the previous history timestamp
suppresses repeat visits on the same day. Clearing history or falling outside
the 100-item limit allows a subsequent visit to count again. These are views,
not guaranteed unique visitors. Clearing history leaves aggregate counts intact.
Deleting a listing removes its counters. Public GET requests have no side effects
on these counts. Sale statistics include existing recorded outcomes from V16.

## Deferred behavior

Auction payments, fulfillment and cloud deployment remain future work. Authentication
supplies new listing sellers; the M1 seller remains as legacy data.
