# Digital Wallet & Payment Platform

A simulated payment platform for sending Turkish lira (TRY) between wallets and paying merchants. All funds are virtual. The project uses no real bank accounts, card details or payment providers.

The main design question is how to keep balances correct when requests arrive concurrently or a payment response gets lost. The wallet service will own all balance changes and record both sides of each transaction. The payment service will track merchant payments and full refunds by reference so it can check an uncertain outcome before retrying.

## Run with Docker Compose

Copy `.env.example` to `.env` and set a different development password for each of the five password variables. Git ignores `.env`. With Docker Engine running, start the stack from the repository root.

```powershell
docker compose up --build -d
```

Docker builds both services with their Maven Wrappers. The first build downloads the Java images and Maven dependencies. Open the [Eureka dashboard](http://localhost:8761/) to see `API-GATEWAY` register. The gateway uses `http://localhost:8080` and returns HTTP 404 until an application route is configured.

```powershell
docker compose ps
docker compose down
```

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

The gateway listens at `http://localhost:8080` and registers as `API-GATEWAY` in the Eureka dashboard. Requests to the gateway return HTTP 404 until an application route is configured.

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

After starting PostgreSQL, set `IDENTITY_DB_PASSWORD` in the shell or IDE that launches Identity Service. Use the value you set for the same variable in `.env`. In PowerShell, you can enter it without echoing the value or putting it in command history.

```powershell
$identityPassword = Read-Host "Identity database password" -AsSecureString
$env:IDENTITY_DB_PASSWORD = [System.Net.NetworkCredential]::new("", $identityPassword).Password
cd backend/identity-service
.\mvnw.cmd verify
java -jar target/identity-service-0.0.1-SNAPSHOT.jar
```

The application listens on `127.0.0.1:8081` and connects to `identity_db` as `identity_app`. If the database host or port differs, set `IDENTITY_DB_URL` to the full JDBC URL. Flyway creates the account schema on startup. Hibernate validates the user mapping against that schema.

To include the PostgreSQL mapping, repository and registration tests, set `IDENTITY_TEST_DB_URL` and `IDENTITY_TEST_DB_PASSWORD` for a dedicated test database owned by `identity_app`. Flyway applies pending migrations to that database. The tests roll back their inserts. Run the following command from `backend/identity-service`.

```powershell
.\mvnw.cmd "-Dtest=*Test,*Tests,*IT" verify
```

### Customer registration

Send a request directly to Identity Service from PowerShell. This creates a customer in the configured database.

```powershell
$body = @{
    email = 'customer@example.test'
    password = 'local test passphrase'
} | ConvertTo-Json
Invoke-RestMethod -Method Post -Uri 'http://127.0.0.1:8081/api/v1/auth/register' -ContentType 'application/json' -Body $body
```

The request accepts only `email` and `password`. Any additional field, including `role`, results in HTTP 400 and no account is created. The server assigns the customer role and normalizes the email address.

Passwords must contain at least 15 Unicode code points and fit within 72 UTF-8 bytes.

| HTTP status | Response |
| --- | --- |
| 201 Created | Account `id`, normalized `email`, `role` (`CUSTOMER`) and `status` (`ACTIVE`) |
| 400 Bad Request | Invalid JSON, unexpected fields or failed validation. Validation errors include a `fields` array of invalid field names. |
| 409 Conflict | The normalized email is already registered. |

The 400 and 409 responses use `application/problem+json`.
