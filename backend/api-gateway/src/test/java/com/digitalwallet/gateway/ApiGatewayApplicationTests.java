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
	static void configureTestRoute(DynamicPropertyRegistry registry) {
		String route = "spring.cloud.gateway.server.webflux.routes[0].";
		registry.add(route + "id", () -> "test-upstream");
		registry.add(route + "uri", () -> "http://127.0.0.1:" + upstream.getAddress().getPort());
		registry.add(route + "predicates[0]", () -> "Path=/test/echo");
	}

	@AfterAll
	static void stopUpstream() {
		upstream.stop(0);
	}

	@Test
	void forwardsTheMatchingPathAndQueryToTheUpstream() throws IOException, InterruptedException {
		var response = get("/test/echo?source=gateway");

		assertThat(response.statusCode()).isEqualTo(200);
		assertThat(response.body()).isEqualTo("/test/echo?source=gateway");
	}

	@Test
	void returnsNotFoundWhenNoRouteMatches() throws IOException, InterruptedException {
		var response = get("/unmapped");

		assertThat(response.statusCode()).isEqualTo(404);
	}

	private HttpResponse<String> get(String path) throws IOException, InterruptedException {
		var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
				.timeout(Duration.ofSeconds(10))
				.GET()
				.build();

		try (var client = HttpClient.newHttpClient()) {
			return client.send(request, HttpResponse.BodyHandlers.ofString());
		}
	}

	private static HttpServer startUpstream() {
		try {
			var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
			server.createContext("/test/echo", exchange -> {
				try (exchange) {
					byte[] body = exchange.getRequestURI().toASCIIString().getBytes(StandardCharsets.UTF_8);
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
