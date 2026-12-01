package com.example.shop.converters;

import java.math.BigDecimal;

import javax.sql.DataSource;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlSettings;
import io.github.rponte.penitent.boot.PlsqlSettingsCustomizer;
import io.github.rponte.penitent.convert.PlsqlConverter;
import io.github.rponte.penitent.convert.PlsqlConverters;
import io.github.rponte.penitent.spring.SpringPlsqlPackages;

/**
 * The converters of the application, at three levels: for every interface, for one interface, and replacing one of
 * the first for one interface.
 *
 * <p>The starter gives an interface it registers only the application's settings, so an interface with converters of
 * its own is created here, by hand, with {@link SpringPlsqlPackages}: nested in this class, so that the starter's scan,
 * which skips nested interfaces, does not register it a second time. Created by hand, it is not in the validation at
 * startup either, which covers what the starter registers.
 */
@Configuration(proxyBeanMethods = false)
public class ConvertersConfiguration {

	/**
	 * For every interface the starter registers: the starter builds the {@code PlsqlSettings} and applies each
	 * customizer. {@code Money} with {@code ofNullable}, which keeps {@code null} without calling the functions;
	 * {@code Sku} with a class of its own.
	 */
	@Bean
	PlsqlSettingsCustomizer shopConverters() {
		return settings -> settings.withConverters(PlsqlConverters.of(
				PlsqlConverter.ofNullable(Money.class, BigDecimal.class, Money::amount, Money::new),
				new SkuConverter()));
	}

	/** The application's converters, and one of its own: {@link PaymentStatus} by its code, for every method. */
	@Bean
	PaymentReports paymentReports(DataSource dataSource, PlsqlSettings settings) {
		PlsqlConverters own = PlsqlConverters.of(
				PlsqlConverter.enumByCode(PaymentStatus.class, String.class, PaymentStatus::code));
		return SpringPlsqlPackages.create(PaymentReports.class, dataSource,
				settings.withConverters(settings.converters().with(own)));
	}

	/**
	 * The application's converters, with another one for {@link Sku}: {@code with} replaces the converter of the same
	 * type, here by one that strips the blanks and upper-cases the text before sending it.
	 */
	@Bean
	Catalog catalog(DataSource dataSource, PlsqlSettings settings) {
		PlsqlConverters normalized = PlsqlConverters.of(PlsqlConverter.ofNullable(Sku.class, String.class,
				sku -> sku.value().strip().toUpperCase(), Sku::new));
		return SpringPlsqlPackages.create(Catalog.class, dataSource,
				settings.withConverters(settings.converters().with(normalized)));
	}

	/** {@code PAYMENTS_PKG}, with {@link PaymentStatus} by its code on every method, without an annotation. */
	@PlsqlPackage("PAYMENTS_PKG")
	public interface PaymentReports {

		int countByStatus(PaymentStatus status);

		PaymentStatus statusOf(java.util.UUID transactionId);
	}

	/** {@code PAYMENTS_PKG}'s prices, with a {@link Sku} normalized before it is sent. */
	@PlsqlPackage("PAYMENTS_PKG")
	public interface Catalog {

		Money priceOf(Sku sku);
	}
}
