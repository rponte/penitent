package com.example.shop;

import org.springframework.boot.SpringApplication;

/** The application on the Oracle of the tests, with {@code ./mvnw spring-boot:test-run}: nothing to install. */
public class TestShopApplication {

	public static void main(String[] args) {
		SpringApplication.from(ShopApplication::main).with(TestShopConfiguration.class).run(args);
	}
}
