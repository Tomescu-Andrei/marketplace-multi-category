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

Each accepted bid must be at least the starting price, or the current highest bid
plus the minimum increment. Sellers cannot bid on their own listing. Updates and
deletion of auction listings are blocked after publication.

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
