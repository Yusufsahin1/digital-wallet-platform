package com.digitalwallet.discovery;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class DiscoveryServerApplicationTests {

	@LocalServerPort
	private int port;

	@Test
	void servesEurekaDashboard() throws IOException, InterruptedException {
		var response = get("/", "text/html");

		assertThat(response.statusCode()).isEqualTo(200);
		assertThat(response.body()).contains("Instances currently registered with Eureka");
	}

	@Test
	void startsWithAnEmptyRegistry() throws IOException, InterruptedException {
		var response = get("/eureka/apps", "application/json");

		assertThat(response.statusCode()).isEqualTo(200);
		assertThat(response.body()).containsPattern("\"application\"\\s*:\\s*\\[\\s*\\]");
	}

	private HttpResponse<String> get(String path, String mediaType) throws IOException, InterruptedException {
		var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
				.header("Accept", mediaType)
				.timeout(Duration.ofSeconds(10))
				.GET()
				.build();

		try (var client = HttpClient.newHttpClient()) {
			return client.send(request, HttpResponse.BodyHandlers.ofString());
		}
	}
}
