package com.example.shop.errors;

import javax.sql.DataSource;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.github.rponte.penitent.boot.PlsqlSettingsCustomizer;
import io.github.rponte.penitent.exception.PlsqlExceptionTranslator;
import io.github.rponte.penitent.exception.PlsqlRoutineRaisedException;
import io.github.rponte.penitent.spring.SpringPlsqlExceptionTranslator;

/**
 * A translator of the application's own, for every interface the starter registers: {@code COUPONS_PKG}'s
 * {@code -20103} becomes {@link CouponExpiredException}, and everything else is left to Spring's translator.
 *
 * <p>Delegating to {@code SpringPlsqlExceptionTranslator}, not to the core's default, is what keeps the rest as it
 * was: given a translator, the starter uses it as it is, so one that delegated to the default would turn every
 * database failure of every interface into a {@code PlsqlExecutionException} instead of Spring's
 * {@code DataAccessException}. A routine's error comes out of Spring's translator as a
 * {@code PlsqlRoutineRaisedException}, whose code and text this one reads, without parsing Oracle's message.
 */
@Configuration(proxyBeanMethods = false)
class ErrorsConfiguration {

	static final int COUPON_EXPIRED = 20103;

	@Bean
	PlsqlSettingsCustomizer couponTranslator(DataSource dataSource) {
		PlsqlExceptionTranslator spring = new SpringPlsqlExceptionTranslator(dataSource);
		return settings -> settings.withExceptionTranslator(failure -> {
			RuntimeException translated = spring.translate(failure);
			if (translated instanceof PlsqlRoutineRaisedException raised && raised.getCode() == COUPON_EXPIRED) {
				return new CouponExpiredException(raised.getReason(), raised);
			}
			return translated;
		});
	}
}
