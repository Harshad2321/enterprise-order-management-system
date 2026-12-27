# HTTP contract

Open [Swagger UI](http://127.0.0.1:8187/swagger-ui/index.html) or [OpenAPI JSON](http://127.0.0.1:8187/v3/api-docs). For a runnable sequence see [client helpers](../tests/client.mjs) and [HTTP checks](../tests/api.mjs). The generated spec describes request DTOs. Dynamic SQL projection shapes are illustrated here and in [table definitions](../web/src/Workspace.tsx).

Send JSON to /api. Login and registration are public. Supply Authorization with scheme Bearer and the returned token on protected requests. Use an Idempotency-Key of 8–100 letters, digits, underscores or hyphens on order placement, actions and stock changes. Keep the same key for the same logical request across network retries. The server returns the original result on replay, and 409 for a different payload. Use separate keys for distinct partial shipments. No retention cutoff is scheduled. Do not send payment details.

|Method and route|Body or arguments|Result|
|---|---|---|
|POST /register|name, email, password of 12–72 characters and at most 72 UTF-8 bytes|201 customer ID|
|POST /login|email, password|id, name, role, token for eight hours|
|GET /me and POST /logout|Current bearer|Profile or session revocation|
|POST /addresses and DELETE /addresses/{id}|address on creation|Owned ID or empty|
|PUT /accounts/{id}|role ADMIN, OPS or CUSTOMER and active boolean|Admin only, revokes target sessions|
|PUT /products|sku, name, category, price in paise, active|Admin upsert and price record|
|POST /warehouses|code, name|Admin site creation|
|POST /stock|sku, warehouse, signed units, reason|Operator adjustment delta|
|POST /orders|See basket below|201 numeric order ID|
|GET /orders/{id}|Owner or staff|Order plus lines, history, payments, shipments, returns|
|POST /orders/{id}/actions|See actions below|Order ID. Payment completion is asynchronous|
|GET /overview|Staff|totals, trend and sites|
|GET /list/{view}|q, status, page, size, ascending, optional customer on orders|rows and more|

List pages start at zero with 20 rows, maximum 100. Search strings are limited to 100 characters. Ordering defaults to descending ID, SKU, warehouse code or exception time depending on view. Use ascending=true to reverse. Customers can query orders, active products and addresses within their scope. Staff also have fulfillment, stock, warehouses, movements, prices, accounts, shipments, returns, payments, reconciliation and exceptions. Audit is admin only. Status represents category for products, role for accounts, warehouse for movements, SKU for prices or a queue state. Order detail prioritizes active items within the 200-record cap for each child collection except allocation lines.

```json
{"customer":2,"channel":"STORE","address":"Example campus, Pune","items":{"MR-101":2,"MR-104":1}}
```

Use an existing active account. A customer must use their own ID and WEB channel. Staff can also select PHONE or STORE. Maximum 40 distinct SKUs and 1,000 units each. Prices come from the server.

|Action|Additional JSON fields|Authority|
|---|---|---|
|AMEND|note as delivery address|Owner or staff|
|CANCEL, PAY|optional scenario|Owner or staff|
|SHIP|ref allocation ID, qty|Staff|
|EXCEPTION, RESUME, DELIVER|ref shipment ID|Staff|
|REQUEST|ref allocation ID, qty, note as reason|Owner or staff|
|APPROVE, REJECT|ref return ID|Staff|
|RECEIVE|ref return ID, disposition RESTOCK or SCRAP, optional scenario|Staff|
|RESOLVE, REPLAY|ref outbox ID awaiting resolution or dead|Admin|

```json
{"action":"PAY","scenario":"TIMEOUT"}
```

Default SUCCESS. Staff may choose TIMEOUT (lost first reply) or FAIL (provider unavailable). Payment also supports DECLINE or PENDING. Admin resolution and replay schedule SUCCESS against the original reference. This is an internal simulator. There is no public webhook. API timestamps are ISO 8601, stored as absolute instants. Money is integer INR paise. An order returns subtotal, discount, tax, total, captured and refunded. Each allocation returns price and tax-inclusive net per unit, qty, shipped and claimed.

Successful mutations generally return 200. Validation produces 400, missing authentication 401, forbidden scope 403, missing record 404, domain conflicts 409 and auth throttling 429. Business errors include message and correlation. Framework and filter errors can differ in shape. Use X-Correlation-ID for investigation. On transport failure retry a keyed mutation with its original key. Re-read before repeating an unkeyed admin change.
