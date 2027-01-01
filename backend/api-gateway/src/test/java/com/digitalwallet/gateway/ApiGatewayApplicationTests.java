package com.digitalwallet.gateway;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(
		webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = "eureka.client.enabled=false"
)
class ApiGatewayApplicationTests {

	private static final String PROFILE = "/api/v1/users/me";
	private static final AtomicInteger profileRequests = new AtomicInteger();
	private static final RSAKey signingKey = generateKey();
	private static final HttpServer upstream = startUpstream();
	private static final HttpServer wallet = startWallet();
	private static final HttpServer payment = startPayment();
	private static final AtomicInteger walletRequests = new AtomicInteger();

	@LocalServerPort
	private int port;

	@DynamicPropertySource
	static void configureInstances(DynamicPropertyRegistry registry) {
		registry.add("spring.cloud.discovery.client.simple.instances.payment-service[0].uri",
				() -> "http://127.0.0.1:" + payment.getAddress().getPort());
		registry.add("spring.cloud.discovery.client.simple.instances.wallet-service[0].uri",
				() -> "http://127.0.0.1:" + wallet.getAddress().getPort());
		registry.add("identity.jwt.jwk-set-uri",
				() -> "http://127.0.0.1:" + upstream.getAddress().getPort() + "/.well-known/jwks.json");
		registry.add("spring.cloud.discovery.client.simple.instances.identity-service[0].uri",
				() -> "http://127.0.0.1:" + upstream.getAddress().getPort());
	}

	@AfterAll
	static void stopUpstream() {
		upstream.stop(0);
		wallet.stop(0);
		payment.stop(0);
	}

	@Test
	void routesOnlyAuthenticatedApplicationMethodsToPayment() throws Exception {
		String path = "/api/v1/merchant-applications";
		var merchant = sign(signingKey, c -> c.claim("role", "MERCHANT"));
		var refresh = sign(signingKey, c -> c.claim("token_use", "refresh"));
		for (String token : new String[]{null, "invalid", refresh}) {
			assertThat(send("POST", path, token).statusCode()).isEqualTo(401);
			assertThat(send("GET", path + "/me", token).statusCode()).isEqualTo(401);
		}
		assertThat(send("POST", path, merchant).statusCode()).isEqualTo(204);
		assertThat(send("GET", path + "/me", merchant).statusCode()).isEqualTo(204);
		assertThat(send("GET", path, merchant).statusCode()).isEqualTo(404);
		assertThat(send("POST", path + "/me", merchant).statusCode()).isEqualTo(404);
	}

	@Test
	void routesOnlyAuthenticatedAdminReviewMethods() throws Exception {
		String path = "/api/v1/admin/merchant-applications";
		var admin = sign(signingKey, c -> c.claim("role", "ADMIN"));
		assertThat(send("GET", path, null).statusCode()).isEqualTo(401);
		assertThat(send("GET", path + "?page=0&size=5", admin).statusCode()).isEqualTo(204);
		assertThat(send("POST", path, admin).statusCode()).isEqualTo(404);
		for (String action : new String[]{"approve", "reject"}) {
			String decision = path + "/" + UUID.randomUUID() + "/" + action;
			assertThat(send("POST", decision, null).statusCode()).isEqualTo(401);
			assertThat(send("POST", decision, admin).statusCode()).isEqualTo(204);
			assertThat(send("GET", decision, admin).statusCode()).isEqualTo(404);
		}
	}

	@Test
	void forwardsAuthenticatedPaymentReadsAndPosts() throws Exception {
		String path = "/api/v1/payments";
		String token = sign(signingKey, claims -> claims.claim("role", "CUSTOMER"));
		assertThat(send("POST", path, null).statusCode()).isEqualTo(401);
		assertThat(send("POST", path, token).statusCode()).isEqualTo(204);
		assertThat(send("GET", path, null).statusCode()).isEqualTo(401);
		assertThat(send("GET", path, token).statusCode()).isEqualTo(204);
		assertThat(send("DELETE", path, token).statusCode()).isEqualTo(404);
	}

	@Test
	void forwardsOnlyAuthenticatedRefundPosts() throws Exception {
		String path = "/api/v1/payments/" + UUID.randomUUID() + "/refunds";
		var merchant = sign(signingKey, claims -> claims.claim("role", "MERCHANT"));
		var refresh = sign(signingKey, claims -> claims.claim("token_use", "refresh"));
		assertThat(send("POST", path, null).statusCode()).isEqualTo(401);
		assertThat(send("POST", path, refresh).statusCode()).isEqualTo(401);
		assertThat(send("POST", path, merchant).statusCode()).isEqualTo(204);
		assertThat(send("GET", path, merchant).statusCode()).isEqualTo(404);
		assertThat(send("POST", "/internal/v1/refunds", merchant).statusCode()).isEqualTo(404);
	}

	private static HttpServer startPayment() {
		try {
			var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
			server.createContext("/api/v1/", exchange -> {
				try (exchange) {
					String bearer = exchange.getRequestHeaders().getFirst("Authorization");
					exchange.sendResponseHeaders(bearer != null && bearer.startsWith("Bearer ") ? 204 : 401, -1);
				}
			});
			server.start();
			return server;
		} catch (IOException exception) {
			throw new UncheckedIOException(exception);
		}
	}

	@Test
	void forwardsOnlyAuthenticatedWalletMethodsToWalletService() throws Exception {
		int before = walletRequests.get();
		var token = sign(signingKey, c -> c.claim("role", "CUSTOMER"));
		assertThat(send("POST", "/api/v1/wallets", token).statusCode()).isEqualTo(204);
		assertThat(send("GET", "/api/v1/wallets/me", token).statusCode()).isEqualTo(204);
		assertThat(send("GET", "/api/v1/wallets", token).statusCode()).isEqualTo(404);
		assertThat(send("POST", "/api/v1/wallets/me", token).statusCode()).isEqualTo(404);
		for (String path : new String[]{"/api/v1/wallets/me/deposits", "/api/v1/wallets/me/withdrawals",
				"/api/v1/wallets/me/transfers"}) {
			assertThat(send("POST", path, token).statusCode()).isEqualTo(204);
			assertThat(send("POST", path, null).statusCode()).isEqualTo(401);
			assertThat(send("GET", path, token).statusCode()).isEqualTo(404);
		}
		String history = "/api/v1/wallets/me/transactions";
		assertThat(send("GET", history + "?page=1&size=5", token).statusCode()).isEqualTo(204);
		assertThat(send("GET", history, null).statusCode()).isEqualTo(401);
		assertThat(send("POST", history, token).statusCode()).isEqualTo(404);
		assertThat(walletRequests.get()).isEqualTo(before + 6);
	}

	@Test
	void rejectsMissingAndRefreshTokensBeforeRoutingToWallet() throws Exception {
		int before = walletRequests.get();
		var refresh = sign(signingKey, c -> c.claim("token_use", "refresh"));
		for (String token : new String[]{null, "invalid", refresh}) {
			assertThat(send("POST", "/api/v1/wallets", token).statusCode()).isEqualTo(401);
			assertThat(send("GET", "/api/v1/wallets/me", token).statusCode()).isEqualTo(401);
		}
		assertThat(walletRequests.get()).isEqualTo(before);
	}

	@Test
	void forwardsValidBearerTokenToProfile() throws Exception {
		var token = sign(signingKey, claims -> claims.claim("role", "CUSTOMER"));
		var result = send("GET", PROFILE, token);
		assertThat(result.statusCode()).isEqualTo(200);
		assertThat(result.body()).isEqualTo("GET " + PROFILE);
	}

	@Test
	void rejectsInvalidTokensBeforeCallingIdentity() throws Exception {
		int before = profileRequests.get();
		assertThat(send("GET", PROFILE).statusCode()).isEqualTo(401);
		assertThat(send("GET", PROFILE, "invalid").statusCode()).isEqualTo(401);
		assertThat(send("GET", PROFILE, sign(generateKey(), c -> c.claim("role", "CUSTOMER"))).statusCode())
				.isEqualTo(401);
		reject(c -> c.issuer("unexpected"));
		reject(c -> c.audience("identity-refresh"));
		reject(c -> c.claim("token_use", "refresh"));
		reject(c -> c.expirationTime(Date.from(Instant.now().minusSeconds(1))));
		reject(c -> c.expirationTime(null));
		reject(c -> c.subject("invalid"));
		assertThat(profileRequests.get()).isEqualTo(before);
	}

	@Test
	void ignoresExpiredAccessTokenOnRefreshAndKeepsJwksInternal() throws Exception {
		var expired = sign(signingKey, c -> c.expirationTime(Date.from(Instant.now().minusSeconds(1))));
		assertThat(send("POST", "/api/v1/auth/refresh", expired).statusCode()).isEqualTo(200);
		assertThat(send("GET", "/.well-known/jwks.json").statusCode()).isEqualTo(404);
	}

	private void reject(Consumer<JWTClaimsSet.Builder> change) throws Exception {
		assertThat(send("GET", PROFILE, sign(signingKey, change)).statusCode()).isEqualTo(401);
	}

	private static RSAKey generateKey() {
		try {
			return new RSAKeyGenerator(2048).keyID("test-key").generate();
		} catch (JOSEException exception) {
			throw new IllegalStateException(exception);
		}
	}

	private static String sign(RSAKey key, Consumer<JWTClaimsSet.Builder> change) throws JOSEException {
		var claims = new JWTClaimsSet.Builder().issuer("identity-service").audience("digital-wallet-api")
				.subject(UUID.randomUUID().toString()).issueTime(Date.from(Instant.now().minusSeconds(60)))
				.expirationTime(Date.from(Instant.now().plusSeconds(600)));
		change.accept(claims);
		var token = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(), claims.build());
		token.sign(new RSASSASigner(key));
		return token.serialize();
	}

	@Test
	void forwardsCustomerRegistrationToTheDiscoveredInstance() throws IOException, InterruptedException {
		var response = send("POST", "/api/v1/auth/register/customer?source=gateway");

		assertThat(response.statusCode()).isEqualTo(200);
		assertThat(response.body()).isEqualTo("POST /api/v1/auth/register/customer?source=gateway");
	}

	@Test
	void forwardsMerchantRegistrationButDoesNotExposeAdminRegistration() throws Exception {
		String path = "/api/v1/auth/register/merchant";
		assertThat(send("POST", path).body()).isEqualTo("POST " + path);
		assertThat(send("OPTIONS", path).statusCode()).isEqualTo(200);
		assertThat(send("GET", path).statusCode()).isEqualTo(404);
		assertThat(send("POST", "/api/v1/auth/register/admin").statusCode()).isEqualTo(404);
	}

	@Test
	void forwardsLoginOnlyForAllowedMethods() throws IOException, InterruptedException {
		var response = send("POST", "/api/v1/auth/login");
		assertThat(response.statusCode()).isEqualTo(200);
		assertThat(response.body()).isEqualTo("POST /api/v1/auth/login");
		assertThat(send("GET", "/api/v1/auth/login").statusCode()).isEqualTo(404);
	}

	@Test
	void routesSessionOperationsOnlyForAllowedMethods() throws IOException, InterruptedException {
		for (String path : new String[]{"/api/v1/auth/refresh", "/api/v1/auth/logout"}) {
			assertThat(send("POST", path).body()).isEqualTo("POST " + path);
			assertThat(send("GET", path).statusCode()).isEqualTo(404);
		}
	}

	@Test
	void forwardsTheReadinessProbe() throws IOException, InterruptedException {
		assertThat(send("OPTIONS", "/api/v1/auth/register/customer").statusCode()).isEqualTo(200);
	}

	@Test
	void returnsNotFoundWhenNoRouteMatches() throws IOException, InterruptedException {
		assertThat(send("POST", "/api/v1/auth/register").statusCode()).isEqualTo(404);
		assertThat(send("OPTIONS", "/api/v1/auth/register").statusCode()).isEqualTo(404);
		assertThat(send("POST", "/api/v1/auth/unmapped").statusCode()).isEqualTo(404);
	}

	@Test
	void doesNotRouteInternalWalletPayments() throws Exception {
		var user = sign(signingKey, c -> c.claim("role", "CUSTOMER"));
		assertThat(send("POST", "/internal/v1/payments", user).statusCode()).isEqualTo(404);
		assertThat(send("GET", "/internal/v1/payments/" + UUID.randomUUID(), user).statusCode()).isEqualTo(404);
		assertThat(send("GET", "/api/v1/auth/register/customer").statusCode()).isEqualTo(404);
	}

	private HttpResponse<String> send(String method, String path) throws IOException, InterruptedException {
		return send(method, path, null);
	}

	private HttpResponse<String> send(String method, String path, String token) throws IOException, InterruptedException {
		var builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
				.timeout(Duration.ofSeconds(10))
				.method(method, HttpRequest.BodyPublishers.noBody());
		if (token != null) {
			builder.header("Authorization", "Bearer " + token);
		}

		try (var client = HttpClient.newHttpClient()) {
			return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
		}
	}

	private static HttpServer startWallet() {
		try {
			var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
			server.createContext("/api/v1/wallets", exchange -> {
				try (exchange) {
					walletRequests.incrementAndGet();
					String bearer = exchange.getRequestHeaders().getFirst("Authorization");
					exchange.sendResponseHeaders(bearer != null && bearer.startsWith("Bearer ") ? 204 : 401, -1);
				}
			});
			server.start();
			return server;
		} catch (IOException exception) {
			throw new UncheckedIOException(exception);
		}
	}

	private static HttpServer startUpstream() {
		try {
			var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
			server.createContext("/.well-known/jwks.json", exchange -> {
				try (exchange) {
					byte[] body = new JWKSet(signingKey.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
					exchange.getResponseHeaders().set("Content-Type", "application/json");
					exchange.sendResponseHeaders(200, body.length);
					exchange.getResponseBody().write(body);
				}
			});
			server.createContext("/", exchange -> {
				try (exchange) {
					if (PROFILE.equals(exchange.getRequestURI().getPath())) {
						profileRequests.incrementAndGet();
						if (exchange.getRequestHeaders().getFirst("Authorization") == null) {
							exchange.sendResponseHeaders(401, -1);
							return;
						}
					}
					String echo = exchange.getRequestMethod() + " " + exchange.getRequestURI().toASCIIString();
					byte[] body = echo.getBytes(StandardCharsets.UTF_8);
					exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
					exchange.sendResponseHeaders(200, body.length);
					exchange.getResponseBody().write(body);
				}
			});
			server.start();
			return server;
		} catch (IOException exception) {
			throw new UncheckedIOException("Could not start the test upstream", exception);
		}
	}
}
