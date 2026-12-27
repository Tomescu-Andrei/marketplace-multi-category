# Auctions (M3)

## Lifecycle and rules

An auction is configured atomically with an `AUCTION` listing. It records a start and
end time, starting price, optional reserve price and minimum increment. Times are
accepted as ISO-8601 offsets and the maximum scheduled wait and auction duration are
30 days. Listings use the same currency as their auction.

The lifecycle is `SCHEDULED` → `OPEN` → `ENDED`, with `CANCELLED` allowed only before
an auction opens. A scheduled worker advances auctions every second; reads and bid
requests also advance due auctions, so a recently opened page does not wait for the
next worker tick. At the end, the highest bid wins if it meets the reserve price.
Without a qualifying bid the auction ends without a winner. The associated listing
then becomes `SOLD` or `CLOSED`. Payments and post-sale fulfillment are outside M3.

Each submitted offer must meet the starting price or raise the current price
by at least the configured increment. Sellers cannot bid on their own listing. Updates and
deletion of auction listings are blocked after publication.

## Automatic bidding and extensions

The auction row lock serializes manual offers, changes to private limits and
the end-of-auction check. The first automatic offer pays the opening price.
An automatic challenger pays at most one increment above the incumbent's
ceiling, capped at its own maximum. Equal limits favor the incumbent. A
manual offer commits its full amount. If the incumbent can match or beat it,
the final counteroffer is capped at the incumbent's maximum. A private limit
alone never satisfies the reserve. Only the public price at close counts.

The leader can increase a limit without changing price or deadline. Limits
cannot be lowered or withdrawn. Only the current leader's remaining ceiling
can affect a later bid because every displaced bidder has already been matched
or exceeded. A losing automatic challenger may have no public bids, but still
appears in personal auctions and receives an outbid notification.

An accepted price change in the last 30 seconds extends the deadline by 60
seconds, at most ten times. An automatic counteroffer counts as part of that
same action. The WebSocket broadcasts the new deadline and extension count
after commit. The step chart follows public prices in acceptance order.
The slider inspects individual points. The participant count covers people
with public bids. No private limit field appears in public responses or events.

## REST endpoints

All write requests require an authenticated session and a current `X-CSRF-TOKEN`.
The browser client fetches the token automatically. For Swagger, first call
`GET /api/v1/auth/csrf`, then provide the returned token header.

| Method | Endpoint | Purpose |
|---|---|---|
| POST | `/api/v1/listings` | Create listing and auction terms in one transaction |
| GET | `/api/v1/listings/{id}/auction` | Read state, prices, current leader and winner |
| GET | `/api/v1/listings/{id}/auction/bids` | Read bid history |
| POST | `/api/v1/listings/{id}/auction/bids` | Place a bid (`{"amount": 125.00}`) |
| GET | `/api/v1/listings/{id}/auction/limit` | Read the signed-in bidder's own maximum |
| PUT | `/api/v1/listings/{id}/auction/limit` | Set or increase the private maximum (`{"amount": 250.00}`) |
| POST | `/api/v1/listings/{id}/auction/cancel` | Cancel a scheduled auction as its seller |

Example listing payload:

```json
{
  "categoryId": 1,
  "title": "Used laptop auction",
  "description": "Working laptop",
  "listingType": "AUCTION",
  "price": null,
  "currency": "RON",
  "attributes": {"brand": "Lenovo", "year": 2022, "original_packaging": false},
  "startsAt": "2026-12-05T12:00:00Z",
  "endsAt": "2026-12-07T12:00:00Z",
  "startingPrice": 100,
  "reservePrice": 150,
  "minimumIncrement": 5
}
```

Invalid auction terms return `400 INVALID_LISTING`; bids that lose a race, fall below
the required increment, or target a closed auction return `409 AUCTION_CONFLICT`.
The auction row is locked inside the bid transaction before checking the leader and
inserting a bid, so concurrent requests are evaluated serially against committed
state. PostgreSQL constraints enforce positive monetary values and valid lifecycle
states.

## Live updates

The detail page opens a same-origin WebSocket at `/ws/auctions/{listingId}`. The first
message is a `snapshot`; later `bid` and `status` events carry the latest auction
state. REST remains the source for full bid history. The UI shows the current offer,
close time, winner and bid form; public visitors can read state and history, while
only signed-in users can bid.

The listing detail countdown uses the browser clock and the server's timestamps.
It updates every second, first toward the start, then toward the end. At zero,
the form waits for the server to confirm the new state and retries if needed.
Only the seller sees **Anulează licitația** while the auction is scheduled.
The seller must confirm cancellation. If bidding has already opened on the
server, a conflict triggers a refresh and the auction remains open.

After a socket error or disconnection the page retries after 1, 2, 4, 8, 16
and then 30 seconds. On reconnection and on returning to a backgrounded tab
it refreshes both auction state and bid history via REST. An older snapshot
cannot roll back a higher offer or reopen a finished auction. Leaving the
listing or reaching a terminal state stops the socket and its retry timer.

The socket is proxied through Nginx in Compose and through Vite in the native dev
server. No broker or extra infrastructure is required for the single-instance local
milestone. A shared pub/sub service would be needed if multiple backend instances
were deployed.

## Personal activity

All paths below are relative to `/api/v1` and require login. Each write requires
the current session's CSRF header and returns 204. List endpoints accept
`limit` (1–100, default 20) and `offset` (default 0).

| Method | Path | Purpose |
|---|---|---|
| GET | `/favorites` | Saved listing details, most recently saved first |
| GET | `/favorites/ids?listingIds=1,2` | Saved IDs among up to 100 requested listings |
| PUT, DELETE | `/favorites/{listingId}` | Save or remove a favorite idempotently |
| GET | `/auctions/mine?role=ALL` | One row per auction, with optional SELLER or BIDDER filter |
| GET | `/notifications` | Personal inbox, newest first |
| GET | `/notifications/unread-count` | Number of unread notifications |
| PUT | `/notifications/{id}/read` | Mark one entry read if it belongs to the current user |
| PUT | `/notifications/read-all` | Mark the current user's entire inbox read |

The auction transaction writes an OUTBID entry for the previous leader only
when a different bidder takes the lead. Closing an auction writes WON for the
winner only if the reserve is satisfied. Rollbacks discard both the change
and its notification. These in-app alerts begin with new events after V14.

For a demo use separate browser sessions for a seller and two buyers. Publish
an auction starting at 100 RON with a minimum step of 10 RON and a reserve of
150 RON. Save it as the first buyer and bid 100 RON, then bid 150 RON as the
second buyer. Check the first buyer's inbox and personal offers, then mark the
alert read. After closing, verify the second buyer's win and the seller's result.
