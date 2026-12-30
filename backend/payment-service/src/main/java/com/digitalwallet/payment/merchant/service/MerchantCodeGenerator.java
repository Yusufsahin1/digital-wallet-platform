package com.digitalwallet.payment.merchant.service;

import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;

import org.springframework.stereotype.Component;

@Component
public class MerchantCodeGenerator {

	public String generate() {
		return String.format(Locale.ROOT, "MRC-%08d", ThreadLocalRandom.current().nextInt(100_000_000));
	}
}
