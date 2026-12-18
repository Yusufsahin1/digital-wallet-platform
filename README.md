# Digital Wallet & Payment Platform

A simulated payment platform for sending Turkish lira (TRY) between wallets and paying merchants. All funds are virtual. The project uses no real bank accounts, card details or payment providers.

The main design question is how to keep balances correct when requests arrive concurrently or a payment response gets lost. The wallet service will own all balance changes and record both sides of each transaction. The payment service will track merchant payments and full refunds by reference so it can check an uncertain outcome before retrying.

## Status

The repository is in initial setup. There are no runnable services or frontend yet.
