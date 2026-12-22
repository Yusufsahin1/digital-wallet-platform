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

	private static final HttpServer upstream = startUpstream();

	@LocalServerPort
	private int port;

	@DynamicPropertySource
	static void configureIdentityInstance(DynamicPropertyRegistry registry) {
		registry.add("spring.cloud.discovery.client.simple.instances.identity-service[0].uri",
				() -> "http://127.0.0.1:" + upstream.getAddress().getPort());
	}

	@AfterAll
	static void stopUpstream() {
		upstream.stop(0);
	}

	@Test
	void forwardsRegistrationToTheDiscoveredInstance() throws IOException, InterruptedException {
		var response = send("POST", "/api/v1/auth/register?source=gateway");

		assertThat(response.statusCode()).isEqualTo(200);
		assertThat(response.body()).isEqualTo("POST /api/v1/auth/register?source=gateway");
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
		assertThat(send("OPTIONS", "/api/v1/auth/register").statusCode()).isEqualTo(200);
	}

	@Test
	void returnsNotFoundWhenNoRouteMatches() throws IOException, InterruptedException {
		assertThat(send("POST", "/api/v1/auth/unmapped").statusCode()).isEqualTo(404);
		assertThat(send("GET", "/api/v1/auth/register").statusCode()).isEqualTo(404);
	}

	private HttpResponse<String> send(String method, String path) throws IOException, InterruptedException {
		var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
				.timeout(Duration.ofSeconds(10))
				.method(method, HttpRequest.BodyPublishers.noBody())
				.build();

		try (var client = HttpClient.newHttpClient()) {
			return client.send(request, HttpResponse.BodyHandlers.ofString());
		}
	}

	private static HttpServer startUpstream() {
		try {
			var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
			server.createContext("/", exchange -> {
				try (exchange) {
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
