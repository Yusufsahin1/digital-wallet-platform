# Digital Wallet & Payment Platform

A simulated payment platform for sending Turkish lira (TRY) between wallets and paying merchants. All funds are virtual. The project uses no real bank accounts, card details or payment providers.

The main design question is how to keep balances correct when requests arrive concurrently or a payment response gets lost. The wallet service will own all balance changes and record both sides of each transaction. The payment service will track merchant payments and full refunds by reference so it can check an uncertain outcome before retrying.

## Discovery server

The Eureka server runs locally with JDK 21. From the repository root, use the Maven Wrapper in PowerShell.

```powershell
cd backend/discovery-server
.\mvnw.cmd clean verify
java -jar target/discovery-server-0.0.1-SNAPSHOT.jar
```

Open the [Eureka dashboard](http://localhost:8761/). The registry stays empty until a client service registers. Press Ctrl+C to stop the server.

To run the packaged server in Docker, build the JAR with `.\mvnw.cmd clean verify` in `backend/discovery-server`, then run these commands from the same directory.

```powershell
docker build -t digital-wallet/discovery-server .
docker run --rm -p 127.0.0.1:8761:8761 digital-wallet/discovery-server
```

The dashboard uses the same address. Stop any locally running Eureka server before publishing that port from Docker.

## API gateway

Start the discovery server first. In a second PowerShell terminal at the repository root, build and run the gateway.

```powershell
cd backend/api-gateway
.\mvnw.cmd verify
java -jar target/api-gateway-0.0.1-SNAPSHOT.jar
```

The gateway listens at `http://localhost:8080` and registers as `API-GATEWAY` in the Eureka dashboard. Requests to the gateway return HTTP 404 until an application route is configured.

Set `EUREKA_SERVER_URL` to use a different registry URL, including the trailing `/eureka/` path. Set `EUREKA_INSTANCE_HOSTNAME` if the gateway needs to advertise a hostname other than `localhost`.
