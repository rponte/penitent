package io.github.rponte.penitent.spring;

import java.util.Objects;

import javax.sql.DataSource;

import org.springframework.dao.DataAccessException;

import io.github.rponte.penitent.PlsqlSettings;
import io.github.rponte.penitent.PlsqlTransactions;

/**
 * {@link PlsqlTransactions} for an application that moves to Spring's transactions a piece at a time: its blocks
 * keep running, set up as the interfaces of {@link SpringPlsqlPackages} next to them are, so that a commit that
 * fails, or a connection that cannot be obtained, arrives as a {@link DataAccessException}.
 *
 * <pre>{@code
 * PlsqlTransactions transactions = SpringPlsqlTransactions.of(dataSource);
 * }</pre>
 *
 * <p>It is the core's {@code PlsqlTransactions}, not a bridge to Spring's: a block takes a connection of its own and
 * commits on its own, outside any Spring transaction, and keeps every refusal. A block inside a Spring transaction,
 * or a Spring transaction inside a block, is refused, and so is an interface of the same {@code DataSource} called
 * inside a block without {@code tx.using}. In a Spring application, Spring owns the transactions: new code uses
 * {@code @Transactional} or {@code TransactionTemplate}, whose interfaces already take part.
 *
 * <p>Create it from the same {@code DataSource} object as the interfaces, which is what the refusal compares. The
 * Spring Boot starter registers one, from the {@code DataSource} and the {@code PlsqlSettings} its interfaces use.
 */
public final class SpringPlsqlTransactions {

	private SpringPlsqlTransactions() {
	}

	/** Transactions on connections of {@code dataSource}, with {@link SpringPlsqlExceptionTranslator}. */
	public static PlsqlTransactions of(DataSource dataSource) {
		return of(dataSource, PlsqlSettings.defaults());
	}

	/**
	 * With {@link PlsqlSettings}. Without an exception translator in the settings, it is
	 * {@link SpringPlsqlExceptionTranslator}; with one, that one is used as it is, as {@link SpringPlsqlPackages}
	 * does.
	 */
	public static PlsqlTransactions of(DataSource dataSource, PlsqlSettings settings) {
		Objects.requireNonNull(dataSource, "dataSource");
		Objects.requireNonNull(settings, "settings");
		return PlsqlTransactions.of(dataSource, SpringPlsqlExceptionTranslator.unlessIn(settings, dataSource));
	}
}
