# Trading, recommendations and local inference

## Demo with two accounts

1. Publish a fixed-price item as the seller. Open it from a different account,
   visit **Profilul vânzătorului** and choose **Scrie vânzătorului** on the item.
2. Open **Mesaje** as the seller. Read and reply. The inbox and newest messages
   refresh every six seconds. Older messages are available in groups of 50.
3. Save an item, then open **Pentru tine**. Publish a third similar item from
   another account if the catalog has no unseen matches.
4. After the sale, choose **Marchează ca vândut** in **Anunțurile mele**,
   enter the actual closing price and confirm. Public searches and the seller's
   active offers omit sold items. Existing conversations and direct links work.
5. For auctions, the closing process records the winning amount automatically
   when the reserve is satisfied. The winner can start a conversation after
   closing. See [bidding rules](auctions.md).

## API

All paths are relative to `/api/v1`. The seller profile is public. Other
operations below require login and writes require the session CSRF header.

| Request | Behavior |
|---|---|
| GET `/sellers/{id}?offset=0` | Public name, username, membership date, sold count and active offers |
| POST `/listings/{id}/messages` | Start or reuse a buyer's thread with the seller |
| GET `/conversations?offset=0` | Most recently updated threads with preview and unread count |
| GET `/conversations/{id}?before=42` | Latest 50 messages in descending ID order, optionally before the given message |
| POST `/conversations/{id}` | Reply in an existing conversation |
| PUT `/conversations/{id}/read?through=43` | Mark incoming messages through this ID as read |
| POST `/listings/{id}/sold` | Owner confirms a fixed-price sale with `{"finalPrice":980.00}` |
| GET `/recommendations` | Up to 12 personalized suggestions with a reason |
| POST `/valuations/local/{listingId}` | Estimate from prior local outcomes |
| POST `/valuations/local/preview` | Estimate a draft before publishing |

Profiles and inboxes fetch 21 rows to detect a next page of 20. Both messaging
writes take `{"body":"Bună ziua!"}` with 1–2,000 characters. The session
determines the sender. Only the two participants can read, reply or acknowledge
messages. Messages are stored as text in PostgreSQL. Deleting the active listing
deletes its conversations. A confirmed sale is final and blocks edits and
deletion. The public listing retains the asking price.

## Personalized ranking

The private feed considers up to 12 recent favorites and 15 recently viewed
listings, deduplicating in favor of favorites. The weight is 2.5 for a favorite
or 1 for a view, divided by 1 + 0.2 times its zero-based position in that list.
For each category, take up to 250 recent active offers excluding the viewer's own,
already viewed and saved items. For each seed, keep up to 24 matches with
TF-IDF cosine similarity of at least 0.12. Sum weighted similarities and explain
each result with the largest contribution. Clearing history removes its signals
on the next feed request. With no matches the feed links back to the catalog.
Messages and private bidding limits are excluded.

## Local estimates

A draft can be sent as follows.

```json
{
  "title": "Laptop Lenovo",
  "listingType": "FIXED_PRICE",
  "draft": {"categoryId": 1, "currency": "RON", "attributes": {"brand": "Lenovo", "year": 2022}}
}
```

The Java model `local-knn-v2` uses up to 500 prior outcomes in the same
category, currency and sale format, excluding the target seller. It requires
matching declared identifiers and brand when supplied. The minimum cosine
similarity is 0.45. Neighbors are weighted by squared similarity with half
weight for every 180 days since sale, 12 months of difference in declared
age, or two years of difference in product year. Missing comparison ages or
years receive a factor of 0.7 when the target has that field. Condition
mismatches receive a factor of 0.55. Broken items are kept separate. The model
checks declared variant fields such as storage and RAM before ranking. When
available it also weights battery health, warranty and usage differences.
The same engine runs during preview, publication, editing and on the detail page.

Keep the strongest match per seller, then the best 12 sellers. With fewer than
three sellers the direct comparison abstains. Otherwise, clip the neighbors' prices to
half through twice the median and exponentiate the weighted mean log price.
Live auction estimates have the highest public bid as a lower bound. The model
does not forecast whether the reserve will be met. Fixed-price outcomes are
self-reported. Winning bids do not establish that payment took place.
These are experimental estimates with no verified real-world accuracy yet.

The local endpoint identifies the source in `basis`. The selection order is

1. `SOLD` uses direct comparisons against recorded sale amounts.
2. `CALIBRATED_SALES` uses `pc-ron-ratio-v1` for supported PC hardware priced in
   RON when direct support is insufficient. Each sale in the last 180 days
   contributes its amount in lei multiplied by the target catalog prediction
   divided by that sale's catalog prediction. Both predictions use the same
   model, so their ratio is dimensionless. Keep ratios from 0.67 through 1.5,
   matching condition and, when both ages are known, an age difference of up
   to 12 months. A missing comparison age gets a weight of 0.7. Prefer closer
   ratios and newer sales (90-day half-life). Require at least five distinct
   sellers and reject samples with an upper quartile over 1.6 times the lower one.
3. `ASKING` uses `asking-knn-v2` for fixed-price products. Apply the direct
   matching rules to up to 500 other active listings ordered by last update.
   At least three distinct sellers are required independently of the sales sample.
4. `INSUFFICIENT_DATA` leaves the price null. The count reports the largest
   qualifying direct sample from a single source. Auctions never use active asks.

The reported quartiles describe the middle half of the sample before clipping,
including the ratio adjustment where applicable. These are descriptive statistics.
Matched attributes are shared by a majority of selected neighbors. The form
flags differences of around 30% from the estimate as a prompt to review details.
Neither that threshold nor the ratio safeguards have been calibrated on real
Romanian transactions. Device scores in normalized or unknown units never enter
this calculation.

## AI dashboard

`GET /api/v1/admin/ai` and the page `/admin/ai` require the dedicated
`users.ai_admin` permission, which defaults to false. Registration cannot
grant it. To grant access to an existing trusted account, verify its ID
and run the following in psql with an authorized database account.

```sql
\prompt 'Verified account ID: ' account_id
UPDATE users SET ai_admin = true WHERE id = :'account_id'::bigint
RETURNING id, username, ai_admin;
```

Reload **Contul meu** and open **Evaluare AI**. To revoke access, set the
flag to false. The server checks it on every request. No username grants
access automatically. Administrators can see closing prices in the most
recent 250 scored transactions, without account identifiers or message content.

Coverage counts the latest saved forecast per retained listing, including
abstentions. A direct estimate without usable neighbors is recorded under
`local-knn-v2` if no other method succeeds. Use the totals across methods
to assess coverage. The p95 column measures Java estimation time on publication
or editing, excluding SQL. Older forecasts have no timings. The full metric
table uses the view below, while the trend and distribution use the latest
250 scored outcomes filtered by category, version, format and currency.
The external experiments use the bundled [evaluation export](ml-expansion.md).

## Prospective evaluation

Publishing or editing stores a prediction in `local_forecasts` before the
outcome is available. The latest edit replaces the prediction. Preview requests
do not modify this record. Historical winning auctions with a known price can
be neighbors but have no retrospective prediction. Run the following in
PostgreSQL to inspect results for subsequently sold listings.

```sql
SELECT model_version, category_id, listing_type, currency,
       sold, predicted, mae, rmse, r_squared
FROM local_forecast_metrics
ORDER BY category_id, listing_type, currency;
```

Compare predicted count with sold count to assess coverage. Errors are computed
only for scored outcomes in their own currency. R² is null for zero variance.
The view can be empty until new listings sell. The integration tests exercise
the metric formulas with controlled fixtures. They do not measure market accuracy.
