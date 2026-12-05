package com.example.shop.startup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.AutoConfigurationPackage;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;

import javax.sql.DataSource;

import com.example.newerrelease.CouponsOfANewerRelease;
import com.example.shop.ShopApplication;
import com.example.shop.TestShopConfiguration;

import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.spring.SpringPlsqlPackages;

/**
 * Example 15, startup: {@code penitent.validation.enabled}, on in the application's {@code application.yaml}, checks
 * every interface the starter registers against the database when the application starts. Each test starts the
 * application itself, as {@code main} does, on the tests' Oracle and without its web server, and closes it.
 *
 * <p>{@link CouponsOfANewerRelease} stands for an application ahead of its schema: it maps {@code COUPONS_PKG} with a
 * routine the package does not have yet. {@link WithANewerRelease} adds its package to the application's, which the
 * starter scans; {@link WithABeanCreatedByHand} declares it as a bean instead, created with
 * {@link SpringPlsqlPackages}, which the validation covers as well.
 */
@DisplayName("Startup: the application refuses to start against a schema that does not match its interfaces")
class StartupValidationTest {

	static final String NO_WEB_SERVER = "--spring.main.web-application-type=none";

	@Test
	@DisplayName("against its schema, the application starts, every interface checked")
	void starts_against_its_schema() {
		// act
		try (ConfigurableApplicationContext application = start()) {

			// assert
			assertThat(application.isActive()).isTrue();
			assertThat(application.getEnvironment().getProperty("penitent.validation.enabled")).isEqualTo("true");
		}
	}

	@Test
	@DisplayName("ahead of its schema, the application does not start, naming the routine that is missing")
	void refuses_a_schema_that_does_not_match() {
		// act, assert
		assertThatThrownBy(() -> start(WithANewerRelease.class).close())
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessage("com.example.newerrelease.CouponsOfANewerRelease.expire(String): routine"
						+ " SHOP.COUPONS_PKG.EXPIRE does not exist. Available: CREATE_COUPON, REDEEM");
	}

	@Test
	@DisplayName("an interface created by hand as a bean is checked too: the application does not start either")
	void refuses_an_interface_created_by_hand() {
		// act, assert
		assertThatThrownBy(() -> start(WithABeanCreatedByHand.class).close())
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessage("com.example.newerrelease.CouponsOfANewerRelease.expire(String): routine"
						+ " SHOP.COUPONS_PKG.EXPIRE does not exist. Available: CREATE_COUPON, REDEEM");
	}

	@Test
	@DisplayName("without the validation, the same application starts, and the mismatch waits for the first call")
	void without_validation() {
		// act
		try (ConfigurableApplicationContext application = start(WithANewerRelease.class,
				"--penitent.validation.enabled=false")) {

			// assert
			CouponsOfANewerRelease coupons = application.getBean(CouponsOfANewerRelease.class);
			assertThatThrownBy(() -> coupons.expire("WELCOME10"))
					.isInstanceOf(PlsqlMappingException.class)
					.hasMessage("expire(String): routine SHOP.COUPONS_PKG.EXPIRE does not exist. Available:"
							+ " CREATE_COUPON, REDEEM");
		}
	}

	/** The application, as {@code main} starts it, on the tests' Oracle, with {@code with}'s sources added. */
	private static ConfigurableApplicationContext start() {
		return SpringApplication.from(ShopApplication::main).with(TestShopConfiguration.class).run(NO_WEB_SERVER)
				.getApplicationContext();
	}

	private static ConfigurableApplicationContext start(Class<?> source, String... args) {
		String[] all = new String[args.length + 1];
		all[0] = NO_WEB_SERVER;
		System.arraycopy(args, 0, all, 1, args.length);
		return SpringApplication.from(ShopApplication::main).with(TestShopConfiguration.class, source).run(all)
				.getApplicationContext();
	}

	/**
	 * Adds {@link CouponsOfANewerRelease}'s package to the packages the starter scans, besides the application's. Not
	 * a {@code @Configuration}, so that no component scan picks it up: only these tests add it.
	 */
	@AutoConfigurationPackage(basePackageClasses = CouponsOfANewerRelease.class)
	static class WithANewerRelease {
	}

	/**
	 * {@link CouponsOfANewerRelease} as a bean created by hand, as an interface with converters of its own is, in
	 * example 4: the starter does not register it, and validates it all the same.
	 */
	static class WithABeanCreatedByHand {

		@Bean
		CouponsOfANewerRelease coupons(DataSource dataSource) {
			return SpringPlsqlPackages.create(CouponsOfANewerRelease.class, dataSource);
		}
	}
}
