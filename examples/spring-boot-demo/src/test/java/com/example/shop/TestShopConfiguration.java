package com.example.shop;

import java.util.concurrent.atomic.AtomicBoolean;

import javax.sql.DataSource;

import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistrar;

import io.github.rponte.penitent.mock.PlsqlMocks;

/**
 * Points the application at {@link ShopDatabase}, and prepares its schema the same way whatever test runs first.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestShopConfiguration {

	/** Once per JVM: enabling editions cannot be undone, and every context of the run shares the database. */
	private static final AtomicBoolean MOCKS_PREPARED = new AtomicBoolean();

	@Bean
	DynamicPropertyRegistrar shopDatabaseProperties() {
		return registry -> {
			registry.add("spring.datasource.url", () -> ShopDatabase.container().getJdbcUrl());
			registry.add("spring.datasource.username", () -> ShopDatabase.container().getUsername());
			registry.add("spring.datasource.password", () -> ShopDatabase.container().getPassword());
		};
	}

	/**
	 * Flyway's migrations, then the prerequisites of Penitent's mocks: editions enabled on {@code SHOP}, and the
	 * package that records the mocked calls. So every context sees the same schema, whichever runs first.
	 *
	 * <p>Editions for synonyms first, which {@code PlsqlMocks.prepare} leaves to the DBA: {@code LOGISTICS}, of example
	 * 9, is a synonym for one of the schema's packages, and a synonym without editions cannot depend on a package with
	 * them, so {@code prepare} would fail with {@code ORA-38819}.
	 */
	@Bean
	FlywayMigrationStrategy migrateAndPrepareMocks(DataSource dataSource) {
		return flyway -> {
			flyway.migrate();
			if (MOCKS_PREPARED.compareAndSet(false, true)) {
				new JdbcTemplate(ShopDatabase.admin()).execute("ALTER USER SHOP ENABLE EDITIONS FOR SYNONYM");
				PlsqlMocks.prepare(ShopDatabase.admin(), dataSource, "SHOP");
			}
		};
	}
}
