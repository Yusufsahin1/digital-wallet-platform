package com.digitalwallet.payment.config;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.time.Duration;

import com.digitalwallet.payment.payment.client.WalletPaymentClient;
import com.digitalwallet.payment.payment.service.PaymentServiceTokenIssuer;
import com.digitalwallet.payment.refund.client.WalletRefundClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.support.RestClientAdapter;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;

@Configuration(proxyBeanMethods = false)
public class WalletClientConfig {

	@Bean
	@LoadBalanced
	RestClient.Builder walletRestClientBuilder(PaymentServiceTokenIssuer paymentServiceTokenIssuer,
			@Value("${payment.wallet.connect-timeout}") Duration connectTimeout,
			@Value("${payment.wallet.read-timeout}") Duration readTimeout) {
		if (connectTimeout.toMillis() < 1 || readTimeout.toMillis() < 1) {
			throw new IllegalArgumentException("Wallet timeouts must be positive");
		}
		var requestFactory = new SimpleClientHttpRequestFactory() {
			@Override
			protected void prepareConnection(HttpURLConnection connection, String method) throws IOException {
				super.prepareConnection(connection, method);
				connection.setInstanceFollowRedirects(false);
			}
		};
		requestFactory.setConnectTimeout(connectTimeout);
		requestFactory.setReadTimeout(readTimeout);
		return RestClient.builder().requestFactory(requestFactory).baseUrl("http://wallet-service")
				.requestInterceptor((request, body, execution) -> {
					String path = request.getURI().getPath();
					String resource = path.equals("/internal/v1/refunds") || path.startsWith("/internal/v1/refunds/")
							? "refunds" : "payments";
					String scope = resource + (HttpMethod.POST.equals(request.getMethod()) ? ".write" : ".read");
					request.getHeaders().setBearerAuth(paymentServiceTokenIssuer.issue(scope));
					try {
						return execution.execute(request, body);
					} catch (IllegalStateException exception) {
						// BlockingLoadBalancerClient has no dedicated exception for an empty registry.
						if ("No instances available for wallet-service".equals(exception.getMessage())) {
							throw new IOException("Wallet service is unavailable", exception);
						}
						throw exception;
					}
				});
	}

	@Bean
	WalletPaymentClient walletPaymentClient(@LoadBalanced RestClient.Builder walletRestClientBuilder) {
		var adapter = RestClientAdapter.create(walletRestClientBuilder.build());
		return HttpServiceProxyFactory.builderFor(adapter).build().createClient(WalletPaymentClient.class);
	}

	@Bean
	WalletRefundClient walletRefundClient(@LoadBalanced RestClient.Builder walletRestClientBuilder) {
		var adapter = RestClientAdapter.create(walletRestClientBuilder.build());
		return HttpServiceProxyFactory.builderFor(adapter).build().createClient(WalletRefundClient.class);
	}
}
