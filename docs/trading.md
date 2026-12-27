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

The Java model `local-knn-v1` uses up to 500 prior outcomes in the same
category, currency and sale format, excluding the target seller. It requires
matching declared identifiers and brand when supplied. The minimum cosine
similarity is 0.45. Neighbors are weighted by squared similarity with half
weight for every 180 days since sale, 12 months of difference in declared
age, or two years of difference in product year. Missing comparison ages or
years receive a factor of 0.7 when the target has that field. Condition
mismatches receive a factor of 0.55.

Keep the strongest match per seller, then the best 12 sellers. With fewer than
three sellers the model abstains. Otherwise, clip the neighbors' prices to
half through twice the median and exponentiate the weighted mean log price.
Live auction estimates have the highest public bid as a lower bound. The model
does not forecast whether the reserve will be met. Fixed-price outcomes are
self-reported. Winning bids do not establish that payment took place.
These are experimental estimates with no verified real-world accuracy yet.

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
