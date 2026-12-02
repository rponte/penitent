package com.example.shop.transactions;

import javax.sql.DataSource;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.github.rponte.penitent.PlsqlTransactions;

/**
 * {@code PlsqlTransactions} for {@link ExplicitCheckout}: the starter does not register one, as Spring's transactions
 * are the way in a Spring application. It is created from the same {@code DataSource} object as the interfaces, so
 * that one called inside a block without {@code tx.using} is refused, rather than run outside the block.
 */
@Configuration(proxyBeanMethods = false)
class TransactionsConfiguration {

	@Bean
	PlsqlTransactions plsqlTransactions(DataSource dataSource) {
		return PlsqlTransactions.of(dataSource);
	}
}
