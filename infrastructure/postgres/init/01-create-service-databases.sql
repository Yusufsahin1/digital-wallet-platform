\getenv identity_password IDENTITY_DB_PASSWORD
\getenv wallet_password WALLET_DB_PASSWORD
\getenv payment_password PAYMENT_DB_PASSWORD
\getenv notification_password NOTIFICATION_DB_PASSWORD

CREATE ROLE identity_app LOGIN PASSWORD :'identity_password';
CREATE ROLE wallet_app LOGIN PASSWORD :'wallet_password';
CREATE ROLE payment_app LOGIN PASSWORD :'payment_password';
CREATE ROLE notification_app LOGIN PASSWORD :'notification_password';

CREATE DATABASE identity_db OWNER identity_app;
CREATE DATABASE wallet_db OWNER wallet_app;
CREATE DATABASE payment_db OWNER payment_app;
CREATE DATABASE notification_db OWNER notification_app;

REVOKE ALL PRIVILEGES ON DATABASE identity_db, wallet_db, payment_db, notification_db, postgres, template1 FROM PUBLIC;
