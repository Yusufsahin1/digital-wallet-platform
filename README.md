# Digital Wallet & Payment Platform

A simulated payment platform for sending Turkish lira (TRY) between wallets and paying merchants. All funds are virtual. The project uses no real bank accounts, card details or payment providers.

The main design question is how to keep balances correct when requests arrive concurrently or a payment response gets lost. The wallet service will own all balance changes and record both sides of each transaction. The payment service will track merchant payments and full refunds by reference so it can check an uncertain outcome before retrying.

## Frontend

Run the React app separately with Node.js 24 and npm. From the repository root, run the following commands.

```powershell
cd frontend
npm ci
npm run dev
```

Start the Docker Compose stack below before opening the app. Open [Create account](http://127.0.0.1:5173/register), select **Personal** or **Business**, then [sign in](http://127.0.0.1:5173/login). Use separate email addresses to test both roles. Business registration creates a merchant account. Receiving payments also requires approval and a merchant code.

At sign-in and session renewal, the app loads the profile from `GET /api/v1/users/me` and keeps it in memory. Customers and merchants share the wallet dashboard. Admins currently land on [My profile](http://127.0.0.1:5173/profile). Select **Sign out** there to end the session. On success the app clears its in-memory session and notifies other open tabs on the same origin through BroadcastChannel.

Merchants can open [Business](http://127.0.0.1:5173/business), enter a business name and description and select **Submit application**. Use the [admin review API](#admin-review) to approve or reject it. Select **Check status** to see the decision. A rejection shows the reason and keeps the previous details editable. After approval, use **Copy code** to share the merchant code. Open a wallet before accepting payments.

After sign-in, the [dashboard](http://127.0.0.1:5173/dashboard) loads the current wallet. Select **Open wallet** to create one if needed. Use the eye icon to hide the balance, copy the 12-digit wallet number with the copy button, or select **Refresh** to load the latest balance. **My profile** opens the account details and sign-out controls.

Select **Deposit** or **Withdraw** on an active wallet. Enter an amount from TRY 1 to 50,000 without grouping separators. The form accepts either a comma or a period and up to two decimal places. After a successful request the dashboard reloads the current balance.

To try **Transfer**, open personal wallets for two different accounts. Copy the receiving wallet's number, then sign in as the sender and fund the wallet. Enter the recipient's 12-digit number and an amount between TRY 0.01 and 25,000.00. Spaces between digits are accepted. Check the number before submitting.

On an active personal wallet, select **Pay** and enter an approved merchant code and a TRY amount from 0.01 to 50,000.00. Choose **Review payment**, verify the code and amount, then select **Confirm payment**. Close the result to refresh your balance and history.

If the result is uncertain, keep the tab open. Select **Pending** and use **Check status** for a recorded payment or **Retry same payment** if the server response was lost. Both actions reuse the original key, code and amount. A retry can complete a request that never reached the server. Reloading the tab restores the details without submitting a payment. Closing the tab can discard them.

**Transaction history** shows the five most recent entries. Select **Show more** for older entries. A transfer appears as a debit for the sender and a credit for the recipient. Use **Refresh** to check for incoming funds. The dashboard reloads both the balance and history after a successful transaction.

Select **Payments** beside **Transaction history** to view sent or received payments, ten per page. A merchant can select **Full refund** on a completed payment. Verify the payment ID and amount before selecting **Confirm refund**. Closing the result reloads the wallet and payments.

If the refund response is lost, reopen the same payment in the same tab and select **Retry same refund**. The browser reuses the key saved for that wallet and payment. A retry can complete the refund. If the status is **Refund pending**, use **Refresh** to check progress.

For deposits, withdrawals and transfers, use **Review pending transaction** in the same tab to retry a lost response with the original amount, recipient (for transfers) and idempotency key. The browser keeps the pending request in wallet-specific session storage across reloads. Closing the tab can discard it. Check the wallet before starting a new transaction in another tab.

The client keeps the access token in memory. It uses the HttpOnly cookie to restore the session on page load and refreshes the token shortly before expiry. A 401 on the initial refresh is expected without a session. Concurrent refresh calls share one request within a tab. Browsers with Web Locks also serialize cookie changes across tabs on the same origin.

The app remembers the language and theme in local storage. English and light mode are the defaults.

Run `npm run build` in `frontend` to check TypeScript and produce a build in `dist`. Vite proxies development requests under `/api` to the gateway on port 8080.

## Run with Docker Compose

Use Docker Compose 2.30.0 or newer for the Kafka topic setup hook.

Copy `.env.example` to `.env` and set a different development password for each of the five password variables. Git ignores `.env`. With Docker Engine running, start the stack from the repository root.

```powershell
docker compose up -d --build --wait
```

If a local PostgreSQL server uses port 5432, set `POSTGRES_PORT=5433` in `.env` before starting. Use a fresh shell if you previously set database passwords in PowerShell. Shell variables take precedence over `.env`.

The first build downloads Java images and Maven dependencies. Identity, Wallet and Payment services wait for PostgreSQL and Eureka. The gateway checks the registration route with an OPTIONS request that creates no accounts. Discovery can take a minute to converge. Open the [Eureka dashboard](http://localhost:8761/) to see `API-GATEWAY`, `IDENTITY-SERVICE`, `WALLET-SERVICE` and `PAYMENT-SERVICE`.

Use the [registration example](#customer-registration) through port 8080. Compose keeps Identity Service on the internal network. To check status or stop the stack while keeping database contents, run the corresponding command below.

```powershell
docker compose ps
docker compose down
```

## Apache Kafka

The local stack runs Apache Kafka 4.3.2 in single-node KRaft mode. The broker and controller share one process. Clients inside Compose use `kafka:9092` over plaintext. No Kafka port is published to the host. This development setup has no replica on another node.

Start Kafka alone and inspect the topics from PowerShell at the repository root.

```powershell
docker compose up -d --wait kafka
docker compose exec kafka /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka:9092 --describe --exclude-internal
```

The Compose startup hook creates `wallet.financial-events.v1` and its dead letter topic `wallet.financial-events.v1.DLT` with three partitions each and replication factor one. It leaves existing topics unchanged. Automatic topic creation is disabled. The health check waits until the broker lists both topics. Each partition should report leader 1.

The `kafka-data` volume keeps messages, KRaft metadata and committed consumer offsets across container replacement. The broker uses a seven-day log retention policy. The financial topics are reserved for application events. No application publishes or consumes them yet.

## Wallet Service

Wallet Service connects to `wallet_db` as `wallet_app` and registers with Eureka on the internal Compose network. Compose checks HTTP responsiveness with `OPTIONS /api/v1/wallets` on internal port 8082. PostgreSQL has its own health check. Neither probe verifies the service's database connection.

The gateway and Wallet Service independently validate access tokens using Identity Service's public keys. Wallet Service derives the owner and wallet type from the token's subject and role. It does not query the current account status. Missing or invalid credentials return 401 and an administrator token returns 403.

Start the full Compose stack and follow the [login example](#login) with a customer or merchant account. Use the same PowerShell session to open a wallet and look it up.

```powershell
$wallets = 'http://127.0.0.1:8080/api/v1/wallets'
$bearer = @{ Authorization = "Bearer $($login.accessToken)" }
Invoke-RestMethod -Method Post -Uri $wallets -Headers $bearer
Invoke-RestMethod -Uri "$wallets/me" -Headers $bearer
```

| Request | Response |
| --- | --- |
| `POST /api/v1/wallets` with an empty body | 201 with the wallet and a Location header pointing to `/api/v1/wallets/me`. A nonempty body returns 400. An existing wallet returns 409. |
| `GET /api/v1/wallets/me` | 200 with the caller's wallet or 404 if they have no wallet. |

Only a wallet number collision triggers another insert. Each attempt runs in its own transaction. Three consecutive collisions return 503.

To start only this service and its dependencies, run the following commands from the repository root.

```powershell
docker compose up -d --build --wait wallet-service
docker compose exec wallet-service curl -i -X OPTIONS http://127.0.0.1:8082/api/v1/wallets
```

Each owner UUID can have one TRY wallet, including closed wallets. Each wallet has a separate 12-digit number for transfers. Balances start at zero and use two decimal places. The customer balance limit is TRY 250,000.00.

### Ledger storage

Flyway V2 creates one TRY system account and a ledger account for each existing zero-balance wallet. V3 fills missing accounts for wallets opened since V2. Both migrations stop if a wallet needing a ledger account has a nonzero balance. Reconcile its history before migrating. Wallet creation now saves the wallet and its ledger account in the same transaction.

Each transaction has two entries on distinct accounts. The source posts the negative amount and the destination posts the positive amount. Deposits originate at the system account and withdrawals end there. PostgreSQL checks both entries against the transaction amount at commit. A unique index prevents adding a third entry later. Direct updates, deletes and truncation are blocked by triggers. A reversal records the opposite entries once and preserves the original transaction.

Ledger amounts use PostgreSQL `NUMERIC` with explicit precision and range checks so fractional kuruş are rejected before rounding. `LedgerService` records both sides of deposits, withdrawals and transfers inside the caller's transaction. It requires an active transaction. The caller is responsible for checking funds and updating wallet balances.

### Financial event outbox

Wallet Flyway V7 adds `outbox_events`. Each new successful posting saves one event in the same PostgreSQL transaction as the balances, ledger entries and receipt or operation result. A failed outbox insert rolls back the posting. Rejections and replays add no events. Existing ledger history is not backfilled. Events remain unpublished until a publisher is added.

The version 1 JSON payload contains `eventId` (the outbox UUID), `eventType`, `eventVersion` (1), `occurredAt` (UTC), `transactionId` (ledger UUID), `amount` (a positive decimal string such as `"12.50"`), `currency` (`TRY`), `sourceUserId`, `destinationUserId`, `paymentId` and `refundId`. User IDs follow the direction of funds. Unused IDs are null.

| Event | Source user | Destination user | Additional IDs | Partition key |
| --- | --- | --- | --- | --- |
| MoneyDeposited | null | Owner | None | transactionId |
| MoneyWithdrawn | Owner | null | None | transactionId |
| TransferCompleted | Sender | Recipient | None | transactionId |
| PaymentPosted | Customer | Merchant | paymentId | paymentId |
| RefundPosted | Merchant | Customer | paymentId, refundId | paymentId |

Payment and refund events report a committed Wallet movement. Payment Service may still be reconciling a lost HTTP response. The original payment and its refund share a partition key and have distinct event and ledger IDs.

After rebuilding Wallet and making a new test transaction, check the most recent events without printing user IDs.

```powershell
docker compose exec postgres psql -U wallet_app -d wallet_db -c "SELECT event_type, transaction_id, attempt_count, published_at FROM outbox_events ORDER BY created_at DESC LIMIT 5"
```

### Deposits and withdrawals

Active customer and merchant wallets accept simulated deposits and withdrawals of TRY 1.00 through 50,000.00. Send a JSON object containing only a numeric `amount`. The API accepts `100.500` and rejects `100.555` because it exceeds whole kuruş precision.

After opening a wallet, reuse `$wallets` and `$bearer` from the example above. Generate a new key for each new operation. To retry a request, rerun only its `Invoke-RestMethod` line.

```powershell
$deposit = $bearer + @{ 'Idempotency-Key' = [guid]::NewGuid().ToString() }
Invoke-RestMethod -Method Post -Uri "$wallets/me/deposits" -Headers $deposit -ContentType 'application/json' -Body '{"amount":100.50}'

$withdrawal = $bearer + @{ 'Idempotency-Key' = [guid]::NewGuid().ToString() }
Invoke-RestMethod -Method Post -Uri "$wallets/me/withdrawals" -Headers $withdrawal -ContentType 'application/json' -Body '{"amount":25}'
```

Success returns HTTP 200 with `transactionId`, `transactionType`, `amount`, `balanceAfter` and `currency`. Invalid amounts, malformed JSON and missing or invalid keys return 400. A missing wallet returns 404. Key conflicts, inactive wallets, insufficient funds and deposits above the customer balance cap return 409.

Each request requires a UUID idempotency key. The service locks the wallet row before checking for an existing receipt. A successful transaction commits the balance change, both ledger entries and the receipt together. Reusing the key on the same wallet with the same operation and amount returns the original transaction ID and balance after that operation. A different amount or operation conflicts. Rolled-back attempts leave no receipt.

### Wallet transfers

`POST /api/v1/wallets/me/transfers` sends TRY 0.01 through 25,000.00 between distinct active customer wallets. The access token identifies the sender. Use the recipient's 12-digit wallet number as a string to preserve leading zeros.

Open two customer wallets and fund the sender. Reuse the sender's `$wallets` and `$bearer` from above and replace the example number with the recipient's wallet number.

```powershell
$transfer = $bearer + @{ 'Idempotency-Key' = [guid]::NewGuid().ToString() }
$body = '{"recipientWalletNumber":"001234567890","amount":25.01}'
Invoke-RestMethod -Method Post -Uri "$wallets/me/transfers" -Headers $transfer -ContentType 'application/json' -Body $body
```

HTTP 200 returns the sender's receipt. Retry with the same key, amount and recipient to retrieve the original result. Changing any request detail while reusing a successful key returns 409. Invalid inputs return 400, a missing sender wallet returns 404 and an ineligible or missing recipient, insufficient funds or a balance limit conflict returns 409.

The service locks both wallets in ID order. Both balances, the debit and credit entries and the sender's receipt commit together. Each wallet's history shows the same transaction ID with opposite amounts.

### Transaction history

`GET /api/v1/wallets/me/transactions?page=0&size=20` returns the signed-in customer's or merchant's ledger entries, newest first. Reuse the wallet URL and bearer header above.

```powershell
$history = Invoke-RestMethod -Uri "$wallets/me/transactions?page=0&size=20" -Headers $bearer
$history.items
```

Each item contains `transactionId`, `transactionType`, `amount`, `currency` and `createdAt`. Positive amounts increase the wallet balance and negative amounts decrease it. Only committed entries appear.

The response includes `page` (default 0), `size` (default 20) and `hasNext`. Increment the page while `hasNext` is true. New transactions can shift page boundaries between requests. A wallet with no entries or a page beyond the last entry returns an empty list. A missing wallet returns 404. Pages outside 0–1,000,000 or sizes outside 1–100 return 400.

### Wallet payment posting

Wallet can post a TRY 0.01 to 50,000.00 payment from an active customer wallet to an active merchant wallet. The two balance updates, the signed ledger entries and the payment result are committed together. Wallet stores successful postings and definitive business rejections by payment ID. A repeated request with the same data returns the stored result. A change to the customer, merchant or amount conflicts.

Wallet exposes the following routes directly to Payment Service on the internal network.

| Request | Required service scope | Result |
| --- | --- | --- |
| `POST /internal/v1/payments` | `payments.write` | Posts or replays the result for `paymentId`. Send `customerId`, `merchantUserId`, `amount` and `currency` alongside it. |
| `GET /internal/v1/payments/{paymentId}` | `payments.read` | Returns the stored result or 404 when there is no stored outcome. |

Both routes return 200 for a stored outcome. A `COMPLETED` outcome includes `transactionId`. A `FAILED` outcome includes `failureReason`. Invalid requests return 400 and valid requests that reuse an ID with different data return 409. A 404 from lookup leaves the outcome unknown to the caller.

Wallet requires an RS256 service token with issuer and subject `payment-service`, audience `wallet-service` and a lifetime of at most 60 seconds. The gateway has no routes for these endpoints.

### Configure local Payment service keys

For an isolated local run, generate a matching key pair with Node.js from the same PowerShell session used to run Compose. This sets environment variables for the current session.

```powershell
$paymentKeys = @'
const { generateKeyPairSync } = require("node:crypto");
const { publicKey, privateKey } = generateKeyPairSync("rsa", { modulusLength: 2048 });
console.log(JSON.stringify({
  publicKey: publicKey.export({ type: "spki", format: "der" }).toString("base64"),
  privateKey: privateKey.export({ type: "pkcs8", format: "der" }).toString("base64")
}));
'@ | node - | ConvertFrom-Json
$env:PAYMENT_SERVICE_JWT_PUBLIC_KEY = $paymentKeys.publicKey
$env:PAYMENT_SERVICE_JWT_PRIVATE_KEY = $paymentKeys.privateKey
Remove-Variable paymentKeys
docker compose up -d --build --wait
```

Compose gives the private key to Payment and the public key to Wallet. Both values can also come from the local, Git-ignored `.env` file. Leave them empty to run the existing user and merchant features without Payment-to-Wallet calls. Recreate both services when replacing the pair.

Payment resolves `wallet-service` through Eureka and Spring Cloud LoadBalancer. Its RestClient connect and read timeouts default to two and five seconds. Override `WALLET_CONNECT_TIMEOUT` and `WALLET_READ_TIMEOUT` for local testing. Payment uses the stored payment ID, releases its database connection before HTTP, and opens a short transaction to apply a definitive result. A timeout or Wallet 5xx leaves the payment pending.

### Wallet full refund posting

Wallet can reverse a successful payment in full using the original customer, merchant and amount. It records a separate `REFUND` ledger transaction and commits it with both balance updates and the refund outcome. Only one refund can succeed per payment. Replaying a refund ID returns its original outcome, including a definitive rejection. An attempt that would exceed the customer balance limit of TRY 250,000.00 leaves both balances unchanged. After a definitive rejection, a different refund ID starts a fresh attempt.

Payment calls `POST /internal/v1/refunds` with `paymentId` and `refundId`. Wallet requires the `refunds.write` service scope and reads the original amount from its payment record. A definitive outcome returns HTTP 200 with `COMPLETED` or `FAILED`.

Payment can look up a single attempt with `GET /internal/v1/refunds/{refundId}` using the `refunds.read` scope. Wallet returns the same outcome format as POST. HTTP 404 means Wallet has no stored outcome yet. Reading an attempt never moves funds.

Payment commits a pending refund attempt and marks the payment `REFUND_PENDING` before the Wallet call. It then applies both final states in a separate transaction. A timeout preserves both pending states. A definitive rejection returns the payment to `COMPLETED` so the merchant can retry with a new key.

### Wallet tests

Run `.\mvnw.cmd verify` from `backend/wallet-service` with JDK 21 for the entity, controller, security and context tests. To include repository and service integration tests, set `WALLET_TEST_DB_URL` and `WALLET_TEST_DB_PASSWORD` for a dedicated PostgreSQL test database owned by `wallet_app`. Flyway applies the migrations. Repository tests roll back their changes. Service tests create a private schema and drop it after the test class finishes.

```powershell
.\mvnw.cmd "-Dtest=*Test,*Tests,*IT" verify
```

To run only the transaction service integration tests with the same database settings, use the following command.

```powershell
.\mvnw.cmd "-Dtest=WalletTransactionServiceIT" test
```

The suite checks that a second PostgreSQL connection can lock an unrelated wallet while both transfer wallets are locked, then access all three after commit. Concurrent requests exercise retries, conflicting recipients, competing debits, the receiving wallet's balance cap and opposite transfer directions. The tests compare each wallet's balance with its signed ledger total and check receipt counts separately because only the sender receives a transfer receipt.

## Payment Service

Payment Service registers with Eureka at `payment-service:8083` on the internal Compose network. It connects to `payment_db` as `payment_app`. Flyway creates the merchant application, profile and payment tables. Hibernate validates the mappings.

### Merchant applications

Start the full stack, [register a merchant](#merchant-registration) and [log in](#login). The gateway and Payment Service verify access tokens independently. Payment requires the MERCHANT role and takes the owner ID from the token.

```powershell
$applications = 'http://127.0.0.1:8080/api/v1/merchant-applications'
$bearer = @{ Authorization = "Bearer $($login.accessToken)" }
$application = @{ businessName = 'Corner Cafe'; businessDescription = 'Coffee and tea' } | ConvertTo-Json
Invoke-RestMethod -Method Post -Uri $applications -Headers $bearer -ContentType 'application/json' -Body $application
Invoke-RestMethod -Uri "$applications/me" -Headers $bearer
```

POST accepts only a nonblank business name (up to 150 characters) and description (up to 500). A valid submission returns 201 with status `PENDING`. Invalid input returns 400. A pending or approved application blocks another submission with 409, including concurrent requests.

GET returns the caller's latest application or 404. If a response is lost, check this endpoint before resubmitting. A rejected application includes the reason and allows a new submission. An approved application includes the merchant code.

### Admin review

Use the [first local admin](#first-local-admin) account in a separate PowerShell session. Follow the login example with the admin credentials, then list pending applications, oldest first. Pages start at zero and default to 20 items. The maximum size is 100. Check `hasNext` for another page.

```powershell
$reviews = 'http://127.0.0.1:8080/api/v1/admin/merchant-applications'
$admin = @{ Authorization = "Bearer $($login.accessToken)" }
$pending = Invoke-RestMethod -Uri "${reviews}?page=0&size=20" -Headers $admin
$pending.items
$id = Read-Host 'Enter the application ID to review'
```

Choose one action. To approve, send an empty body.

```powershell
Invoke-RestMethod -Method Post -Uri "$reviews/$id/approve" -Headers $admin
```

To reject, provide a nonblank reason of up to 500 characters. The merchant can read the reason.

```powershell
Invoke-RestMethod -Method Post -Uri "$reviews/$id/reject" -Headers $admin -ContentType 'application/json' -Body '{"reason":"Please describe the goods or services offered."}'
```

Both actions return 204 on success. A missing application returns 404 and a second decision returns 409. Refresh the list after each decision. In the merchant session, repeat GET on `/api/v1/merchant-applications/me` to check the result.

Payment locks the application row and records the admin ID and review time. Approval creates the merchant profile and code in the same transaction. A duplicate code triggers a fresh transaction. Three consecutive code collisions return 503 without committing an approval.

### Customer payments

Configure the matching [service keys](#configure-local-payment-service-keys), approve a merchant and open both wallets. Log in as a customer through the gateway and fund the customer wallet before posting a payment.

```powershell
$payments = 'http://127.0.0.1:8080/api/v1/payments'
$headers = @{
    Authorization = "Bearer $($login.accessToken)"
    'Idempotency-Key' = [guid]::NewGuid().ToString()
}
$payment = @{ merchantCode = 'MRC-12345678'; amount = 3.00 } | ConvertTo-Json
Invoke-RestMethod -Method Post -Uri $payments -Headers $headers -ContentType 'application/json' -Body $payment
```

Replace the example code with the approved merchant's code. Payment identifies the customer from the access token. The request accepts a merchant code and an amount in whole kuruş. All payments are in TRY.

| HTTP status | Meaning |
| --- | --- |
| 201 | Created a payment with a definitive `COMPLETED` or `FAILED` result. |
| 200 | Replayed the stored result. |
| 202 | The payment is still `PENDING`. |
| 400 | Invalid body or missing, repeated or invalid idempotency key. |
| 404 | Merchant code does not identify an approved profile. |
| 409 | The same customer used the key with different payment data. |

Repeat the exact POST with the same key to read the same payment's latest status. A repeat submission never starts another Wallet call. Use a new key only for a new payment, including a new attempt after a definitive refusal. Payment checks pending operations in the background after a timeout or process restart.

### Payment history

Use the access token from a customer or merchant login. Customers see payments they sent and merchants see payments they received. The service derives ownership from the token. Admin accounts cannot use this endpoint.

```powershell
$headers = @{ Authorization = "Bearer $($login.accessToken)" }
$history = Invoke-RestMethod -Uri "http://127.0.0.1:8080/api/v1/payments?page=0&size=20" -Headers $headers
$history.items | Format-Table id, merchantCode, amount, currency, status, createdAt
```

Results include all payment statuses, newest first, with ID descending for ties. The response contains `items`, `page`, `size` and `hasNext`. Pages start at 0 and accept up to 1,000,000. Size defaults to 20 and accepts 1–100. Reading history never retries a payment.

### Full refunds

Log in as the merchant who received the payment. Copy the ID of a `COMPLETED` payment from payment history. Submit an empty POST body with a UUID idempotency key.

```powershell
$paymentId = Read-Host 'Completed payment ID'
$refunds = "http://127.0.0.1:8080/api/v1/payments/$paymentId/refunds"
$headers = @{
    Authorization = "Bearer $($login.accessToken)"
    'Idempotency-Key' = [guid]::NewGuid().ToString()
}
Invoke-RestMethod -Method Post -Uri $refunds -Headers $headers
```

| HTTP status | Meaning |
| --- | --- |
| 201 | Created an attempt with a definitive `COMPLETED` or `FAILED` result. |
| 200 | Returned the existing definitive outcome for the same key. |
| 202 | The existing or newly created attempt is `PENDING`. |
| 400 | Invalid payment ID or key, or a nonempty request body. |
| 403 | The caller lacks the merchant role. |
| 404 | The payment is absent or belongs to another merchant. |
| 409 | The payment cannot start another refund, including while a refund is pending or after a successful refund. |

An attempt can fail if the merchant balance is insufficient or the refund would raise the customer's balance above TRY 250,000.00. After resolving the issue, use a new key. A replay with the old key returns the stored refusal. A successful full refund leaves a separate REFUND entry in each wallet. The original payment remains visible and its status becomes `REFUNDED`.

### Payment model

Flyway V2 adds `payments`. The model accepts TRY 0.01 through 50,000.00 and rejects fractional kuruş without rounding. A customer can use each idempotency key once. Each payment has a stable UUID, and a successful Wallet transaction can settle only one payment. A version column protects against stale JPA updates.

| Current status | Confirmed event | Next status |
| --- | --- | --- |
| PENDING | Wallet posting succeeded | COMPLETED |
| PENDING | Payment definitively failed | FAILED |
| COMPLETED | Refund started | REFUND_PENDING |
| REFUND_PENDING | Refund succeeded | REFUNDED |
| REFUND_PENDING | Refund definitively failed | COMPLETED |

A timeout leaves the operation pending until its outcome is known. Refund transitions preserve the original Wallet transaction ID. The entity enforces transitions and database checks enforce valid field combinations.

### Automatic reconciliation

Payment checks pending payments and refund attempts in the background. It queries Wallet first and only resubmits the original request with the same IDs after a lookup returns 404. A timeout, a Wallet 5xx or an empty Wallet instance list leaves the operation pending. Replaying a public request only reads the current state.

In Compose, Payment registers its current container IP with Eureka. This lets Gateway follow address changes after a restart without relying on a cached Docker hostname. The service ID remains `payment-service`.

| Optional environment variable | Default | Meaning |
| --- | --- | --- |
| `RECONCILIATION_INTERVAL` | `30s` | Delay before the first run and between the end of one run and the next start |
| `RECONCILIATION_MINIMUM_AGE` | `60s` | Minimum age of a payment or refund attempt before its first check |
| `RECONCILIATION_BATCH_SIZE` | `50` | Maximum records per type per run, up to 50 payments and 50 refunds by default |

Before calling Wallet, Payment reserves the next check in PostgreSQL. If the operation remains pending, the delay increases from 1 to 2, 4, 8 and then 15 minutes. It stays at 15 minutes across further attempts. Restarts preserve this schedule. Only pending rows are eligible. Retry count alone never causes a rejection.

### Verify payment and refund recovery

Run this check from the repository root with Windows PowerShell 5.1, Node.js and Docker Compose 2.30.0 or newer.

```powershell
.\scripts\verify-payment-recovery.ps1
```

The script builds an isolated Compose project with temporary credentials, service keys and a random loopback gateway port. It registers two users, approves a merchant and deposits TRY 10 through the gateway. For both payment and refund, the script stops Wallet, expects HTTP 202 and restarts Payment with Wallet. It waits for automatic reconciliation before replaying the original key. It checks the operation and transaction IDs, both balances and the paired ledger entries using read-only queries.

Allow several minutes for builds and recovery. The test uses a 3-second scheduling delay and a 45-second minimum age. It prints `Payment and refund recovery passed.` on success and removes its test containers and volumes on exit. The project name appears at startup for troubleshooting.

### Payment Service checks

To start the service with PostgreSQL and Eureka from the repository root, run the following commands.

```powershell
docker compose up -d --build --wait payment-service
docker compose ps payment-service
docker compose exec payment-service curl -i -X OPTIONS http://127.0.0.1:8083/api/v1/merchant-applications
```

The Compose probe checks HTTP responsiveness without submitting an application. Check the [Eureka dashboard](http://localhost:8761/) for registration. To verify the database connection and Flyway initialization, run the following commands while the service is running.

```powershell
docker compose exec postgres psql -U postgres -d payment_db -c "SELECT datname, usename FROM pg_stat_activity WHERE datname = 'payment_db' AND usename = 'payment_app' LIMIT 1"
docker compose exec postgres psql -U postgres -d payment_db -c "SELECT count(*) FROM flyway_schema_history"
```

For local development, run `.\mvnw.cmd clean verify` in `backend/payment-service` with JDK 21. The context test excludes the database. To run the application outside Compose, set `PAYMENT_DB_PASSWORD` and, if needed, `PAYMENT_DB_URL` in the process environment. The default URL is `jdbc:postgresql://127.0.0.1:5432/payment_db`. Eureka is disabled by default outside Compose.

To include integration tests, set `PAYMENT_TEST_DB_URL` and `PAYMENT_TEST_DB_PASSWORD` for a dedicated empty PostgreSQL database owned by `payment_app`. From `backend/payment-service` run `.\mvnw.cmd "-Dtest=*Test,*Tests,*IT" verify`. Tests use a mocked JWT decoder and real database constraints. Review and concurrency tests remove their committed test rows.

## Discovery server

The Eureka server runs locally with JDK 21. From the repository root, use the Maven Wrapper in PowerShell.

```powershell
cd backend/discovery-server
.\mvnw.cmd clean verify
java -jar target/discovery-server-0.0.1-SNAPSHOT.jar
```

Open the [Eureka dashboard](http://localhost:8761/). The registry stays empty until a client service registers. Press Ctrl+C to stop the server.

## API gateway

Start the discovery server first. In a second PowerShell terminal at the repository root, build and run the gateway.

```powershell
cd backend/api-gateway
.\mvnw.cmd verify
java -jar target/api-gateway-0.0.1-SNAPSHOT.jar
```

The gateway listens at `http://localhost:8080` and registers as `API-GATEWAY`. It forwards POST and OPTIONS for `register/customer`, `register/merchant`, `login`, `refresh` and `logout` under `/api/v1/auth` to `lb://identity-service`. It also accepts authenticated GET requests for `/api/v1/users/me` and the [wallet routes](#wallet-service). Unlisted paths return HTTP 404. A matching request can return HTTP 503 while no instance is available through Eureka.

The gateway obtains the public RSA signing key from Identity's internal `/.well-known/jwks.json` endpoint. The JWT header's `kid` identifies the key. In Compose, `IDENTITY_JWK_SET_URI` points to `http://identity-service:8081/.well-known/jwks.json`. For host runs it defaults to `http://127.0.0.1:8081/.well-known/jwks.json`. Use a trusted HTTPS endpoint outside local development. Only Identity Service mounts the private key volume.

Set `EUREKA_SERVER_URL` to use a different registry URL, including the trailing `/eureka/` path. Set `EUREKA_INSTANCE_HOSTNAME` if the gateway needs to advertise a hostname other than `localhost`.

## PostgreSQL

The Compose stack uses one PostgreSQL instance with four databases. Each service has its own login and owns its database. Application roles use only their own credentials.

| Service | Database | Login | Password variable |
| --- | --- | --- | --- |
| Identity | `identity_db` | `identity_app` | `IDENTITY_DB_PASSWORD` |
| Wallet | `wallet_db` | `wallet_app` | `WALLET_DB_PASSWORD` |
| Payment | `payment_db` | `payment_app` | `PAYMENT_DB_PASSWORD` |
| Notification | `notification_db` | `notification_app` | `NOTIFICATION_DB_PASSWORD` |

Start PostgreSQL by itself with `docker compose up -d --wait postgres`. Connect from the host at `127.0.0.1:5432` or from within the Compose network at `postgres:5432`. Set `POSTGRES_PORT` if port 5432 is already in use on the host. The `postgres` administrator is reserved for local database administration.

The initialization SQL runs when PostgreSQL first creates the data directory. `docker compose down` leaves the named volume in place. Editing a password in `.env` after initialization requires changing the matching role password in PostgreSQL.

## Identity service

For local development with JDK 21 and Docker, run this PowerShell script from the repository root. It starts PostgreSQL, detects its published port and reads the Identity password from the database container. It runs Identity Service on the host with the Maven Wrapper. Stop it with Ctrl+C.

```powershell
.\scripts\run-identity.ps1
```

The local service listens on `127.0.0.1:8081` and connects to `identity_db` as `identity_app`. Flyway applies migrations and Hibernate validates the mapping. To launch from an IDE instead, set `IDENTITY_DB_PASSWORD` and `IDENTITY_DB_URL` in the run configuration. For example, use `jdbc:postgresql://127.0.0.1:5433/identity_db` for host port 5433. Eureka is off by default for local development. Set `EUREKA_ENABLED=true` to register with a locally running Eureka server.

To include the PostgreSQL mapping, repository and registration tests, set `IDENTITY_TEST_DB_URL` and `IDENTITY_TEST_DB_PASSWORD` for a dedicated test database owned by `identity_app`. Flyway applies pending migrations to that database. Use a database without admins and leave the admin variables unset. The concurrent bootstrap test commits and removes its own admin. Other registration tests roll back their inserts. Run the following command from `backend/identity-service`.

```powershell
.\mvnw.cmd "-Dtest=*Test,*Tests,*IT" verify
```

### Customer registration

This request creates a customer through the Compose gateway. To test the local Java process directly, change port 8080 to 8081. Both modes use the same development database.

```powershell
$body = @{
    email = 'customer@example.test'
    password = 'local test passphrase'
} | ConvertTo-Json
Invoke-RestMethod -Method Post -Uri 'http://127.0.0.1:8080/api/v1/auth/register/customer' -ContentType 'application/json' -Body $body
```

The request accepts only `email` and `password`. Any additional field, including `role`, results in HTTP 400 and no account is created. The server assigns the customer role and normalizes the email address.

Passwords must contain at least 15 Unicode code points and fit within 72 UTF-8 bytes.

| HTTP status | Response |
| --- | --- |
| 201 Created | Account `id`, normalized `email`, `role` (`CUSTOMER`) and `status` (`ACTIVE`) |
| 400 Bad Request | Invalid JSON, unexpected fields or failed validation. Validation errors include a `fields` array of invalid field names. |
| 409 Conflict | The normalized email is already registered. |

The 400 and 409 responses use `application/problem+json`.

### Merchant registration

Use a separate email for the merchant account. The same validation and email uniqueness rules apply across roles. The server assigns `MERCHANT` and `ACTIVE`. Registration alone does not grant payment approval.

```powershell
$body = @{ email = 'merchant@example.test'; password = 'local merchant passphrase' } | ConvertTo-Json
Invoke-RestMethod -Method Post -Uri 'http://127.0.0.1:8080/api/v1/auth/register/merchant' -ContentType 'application/json' -Body $body
```

### First local admin

Optionally set both `IDENTITY_ADMIN_EMAIL` and `IDENTITY_ADMIN_PASSWORD` in the ignored `.env` before starting Compose. Use a fresh address and the same password rules as registration. For a host JVM, set both process variables directly. Leave both empty to disable setup.

Identity creates the first admin at startup. Incomplete or invalid credentials and email collisions with customers or merchants stop startup. An existing admin keeps its password and prevents creation of another admin. After creation, clear both values and recreate the Identity container. Use the normal login endpoint. There is no public admin registration route.

### Login

Use the same `$body` as the registration example. This command keeps the access token in memory and prints only its type and lifetime in seconds.

```powershell
$auth = 'http://127.0.0.1:8080/api/v1/auth'
$login = Invoke-RestMethod -Method Post -Uri "$auth/login" -ContentType 'application/json' -Body $body -SessionVariable walletSession
$login | Select-Object tokenType, expiresIn
```

An active account with valid credentials receives HTTP 200 with `accessToken`, `tokenType` (`Bearer`) and `expiresIn` (900 seconds). Missing, malformed or extra fields return HTTP 400. Unknown accounts, incorrect passwords and suspended accounts return the same HTTP 401 response.

Identity signs access tokens with RS256. The token identifies the account by UUID and includes its role. The issuer is `identity-service` and the audience is `digital-wallet-api`.

For development, Identity generates a 3072-bit RSA key on first use. Compose keeps it in the `identity-keys` volume. A local Java process uses a separate `~/.digital-wallet/identity/identity.key` file by default. Set `IDENTITY_JWT_KEY_DIRECTORY` to choose another private directory. The PKCS#8 key file is unencrypted. Keep it outside the repository and restrict access to the service account. Removing the key changes the signing identity on the next start.

### Current user profile

Reuse the login response above to request your profile through the gateway. Use the same environment for login and profile requests because the host and Compose have separate signing keys.

```powershell
Invoke-RestMethod -Uri 'http://127.0.0.1:8080/api/v1/users/me' -Headers @{ Authorization = "Bearer $($login.accessToken)" }
```

The gateway checks the RS256 signature, issuer, audience, timestamps and account ID format before forwarding the bearer token. Identity verifies the token again, checks the role and account status, and returns the current ID, email, role and status. Missing, expired or invalid tokens, including refresh tokens, return HTTP 401. A valid token without an allowed role or an active account returns HTTP 403.

### Refresh and logout

Login sets an HttpOnly, SameSite=Strict cookie named `refresh_token` scoped to `/api/v1/auth`. Keep the same host throughout the session. The local Compose stack and PowerShell launcher allow HTTP on loopback. Set `REFRESH_COOKIE_SECURE=true` for HTTPS. The Java application defaults to secure cookies.

Reuse the session and base URL from login. Both operations require the custom header below and an empty request body. Keep cross-origin access restricted to trusted clients.

```powershell
$headers = @{ 'X-Requested-With' = 'XMLHttpRequest' }
$login = Invoke-RestMethod -Method Post -Uri "$auth/refresh" -WebSession $walletSession -Headers $headers
$login | Select-Object tokenType, expiresIn
Invoke-RestMethod -Method Post -Uri "$auth/logout" -WebSession $walletSession -Headers $headers
```

| Operation | Result |
| --- | --- |
| Refresh | 200 with a fresh access token and a replacement cookie. The original seven-day deadline stays fixed. |
| Missing, invalid or expired session | 401 and a cleared cookie. Sign in again. |
| Missing or incorrect custom header | 403 for either operation. |
| Logout | 204 and a cleared cookie. Existing access tokens retain their original expiry. |

Send only one refresh request at a time. Reusing a rotated token revokes that login session, including its latest refresh token. Other logins remain independent. On an uncertain refresh result, sign in again instead of retrying a stale cookie.

Refresh JWTs use the `identity-refresh` audience and `token_use=refresh`. PostgreSQL stores the account, session ID, current token ID and expiry. Each rotation locks the session row and checks the account status and current role. An hourly job removes expired sessions.
