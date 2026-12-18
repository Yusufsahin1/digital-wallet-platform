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
