package com.example.shop.transactions;

import javax.sql.DataSource;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.github.rponte.penitent.PlsqlSettings;
import io.github.rponte.penitent.PlsqlTransactions;
import io.github.rponte.penitent.spring.SpringPlsqlExceptionTranslator;

/**
 * {@code PlsqlTransactions} for {@link ExplicitCheckout}: the starter does not register one, as Spring's transactions
 * are the way in a Spring application (#245 discusses whether it should). Declared by hand, it should match the
 * interfaces next to it:
 *
 * <ul>
 * <li><b>the same {@code DataSource} object,</b> so that an interface called inside a block without {@code tx.using}
 * is refused, rather than run outside the block;
 * <li><b>the starter's {@code PlsqlSettings},</b> built from {@code penitent.*} and the {@code PlsqlSettingsCustomizer}
 * beans;
 * <li><b>Spring's exception translator,</b> unless the settings bring one, as {@code SpringPlsqlPackages.create} does
 * for the interfaces: a commit that fails then arrives as Spring's {@code DataAccessException}, not as Penitent's
 * {@code PlsqlExecutionException}, which {@code PlsqlTransactions.of(dataSource)} alone would give.
 * </ul>
 */
@Configuration(proxyBeanMethods = false)
class TransactionsConfiguration {

	@Bean
	PlsqlTransactions plsqlTransactions(DataSource dataSource, PlsqlSettings settings) {
		PlsqlSettings withTranslator = settings.exceptionTranslator().isPresent() ? settings
				: settings.withExceptionTranslator(new SpringPlsqlExceptionTranslator(dataSource));
		return PlsqlTransactions.of(dataSource, withTranslator);
	}
}
