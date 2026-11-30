package com.example.shop;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * A small shop: customers, products and orders, kept in PL/SQL packages that Penitent maps to Java interfaces. Each
 * example is a package of its own under {@code com.example.shop}, with its interfaces, its migrations and its tests.
 */
@SpringBootApplication
public class ShopApplication {

	public static void main(String[] args) {
		SpringApplication.run(ShopApplication.class, args);
	}
}
