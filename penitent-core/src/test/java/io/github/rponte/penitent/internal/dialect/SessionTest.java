package io.github.rponte.penitent.internal.dialect;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import oracle.jdbc.OracleConnection;

/**
 * A connection's session and dialect (#562), over fake connections: the dialect chosen by the database's major
 * version, and the session kept for a physical connection, whatever wrapper a pool's lease hands out.
 */
class SessionTest {

	@Test
	@DisplayName("a dialect per major version, each the one before's with what it changed; a version between two is the"
			+ " lower's")
	void dialect_by_version() {
		assertThat(OracleDialect.of(11)).isExactlyInstanceOf(Oracle11.class);
		assertThat(OracleDialect.of(12)).isExactlyInstanceOf(Oracle12.class).isInstanceOf(Oracle11.class);
		assertThat(OracleDialect.of(18)).isExactlyInstanceOf(Oracle18.class).isInstanceOf(Oracle12.class);
		assertThat(OracleDialect.of(19)).isExactlyInstanceOf(Oracle19.class).isInstanceOf(Oracle18.class);
		assertThat(OracleDialect.of(20)).isExactlyInstanceOf(Oracle19.class);
		assertThat(OracleDialect.of(21)).isExactlyInstanceOf(Oracle21.class).isInstanceOf(Oracle19.class);
		assertThat(OracleDialect.of(22)).isExactlyInstanceOf(Oracle21.class);
		assertThat(OracleDialect.of(23)).isExactlyInstanceOf(Oracle23.class).isInstanceOf(Oracle21.class);
		assertThat(OracleDialect.of(23)).isSameAs(OracleDialect.of(23));
		assertThat(OracleDialect.of(19).major()).isEqualTo(19);
	}

	@Test
	@DisplayName("the facts of each version: Oracle's JSON type from 21c, a BOOLEAN in SQL from 23ai, a LONG in a"
			+ " RECORD from 18c")
	void facts_by_version() {
		assertThat(OracleDialect.of(12).hasJsonType()).isFalse();
		assertThat(OracleDialect.of(19).hasJsonType()).isFalse();
		assertThat(OracleDialect.of(21).hasJsonType()).isTrue();
		assertThat(OracleDialect.of(23).hasJsonType()).isTrue();
		assertThat(OracleDialect.of(21).hasSqlBoolean()).isFalse();
		assertThat(OracleDialect.of(23).hasSqlBoolean()).isTrue();
		assertThat(OracleDialect.of(12).carriesLongInRecord()).isFalse();
		assertThat(OracleDialect.of(18).carriesLongInRecord()).isTrue();
		assertThat(OracleDialect.of(23).carriesLongInRecord()).isTrue();
		for (int major : new int[] { 18, 19, 21, 23 }) {
			OracleDialect dialect = OracleDialect.of(major);
			assertThat(dialect.hasQualifiedExpressions()).isTrue();
			assertThat(dialect.readsJsonClobWhole()).isTrue();
			assertThat(dialect.keepsPackageStateAcrossEditions()).isTrue();
		}
		assertThat(OracleDialect.of(12).hasQualifiedExpressions()).isFalse();
		assertThat(OracleDialect.of(12).readsJsonClobWhole()).isFalse();
		assertThat(OracleDialect.of(12).keepsPackageStateAcrossEditions()).isFalse();
	}

	@Test
	@DisplayName("the views of a package's types from 12.1 on: 11.2 reads its types from ALL_ARGUMENTS (#451)")
	void package_type_views_by_version() {
		assertThat(OracleDialect.of(11).hasPlsqlTypeViews()).isFalse();
		for (int major : new int[] { 12, 18, 19, 21, 23 }) {
			assertThat(OracleDialect.of(major).hasPlsqlTypeViews()).isTrue();
		}
		assertThat(OracleDialect.of(11).major()).isEqualTo(11);
	}

	@Test
	@DisplayName("a session read once per physical connection, across a pool's leases, and one for each other connection")
	void kept_per_physical_connection() {
		AtomicInteger reads = new AtomicInteger();
		OracleConnection physical = physical(23, 19, reads);

		Session first = Session.of(lease(physical));
		Session second = Session.of(lease(physical));

		assertThat(second).isSameAs(first);
		assertThat(reads).hasValue(1);
		assertThat(first.driver().driver()).isEqualTo(23);
		assertThat(first.dialect()).isSameAs(OracleDialect.of(19));

		Session other = Session.of(lease(physical(19, 12, reads)));
		assertThat(other).isNotSameAs(first);
		assertThat(other.dialect()).isExactlyInstanceOf(Oracle12.class);
	}

	@Test
	@DisplayName("the database's character set read with the session, once per physical connection, without a connection to ask it")
	void charset_read_with_the_session() {
		AtomicInteger reads = new AtomicInteger();
		AtomicInteger charsetReads = new AtomicInteger();
		OracleConnection physical = physical(23, 23, reads, () -> {
			charsetReads.incrementAndGet();
			return 873;
		});
		Session session = Session.of(lease(physical));

		assertThat(session.charset()).isEqualTo(873);
		assertThat(Session.of(lease(physical)).charset()).isEqualTo(873);
		assertThat(charsetReads).hasValue(1);
	}

	@Test
	@DisplayName("a character set the driver does not give is -1, kept with the session: a check of a value goes on as before")
	void charset_not_given_kept_as_unknown() {
		AtomicInteger charsetReads = new AtomicInteger();
		OracleConnection physical = physical(23, 23, new AtomicInteger(), () -> {
			charsetReads.incrementAndGet();
			throw new IllegalStateException("not given");
		});
		Session session = Session.of(lease(physical));

		assertThat(session.charset()).isEqualTo(-1);
		assertThat(session.charset()).isEqualTo(-1);
		assertThat(charsetReads).hasValue(1);
	}

	/** A pool's wrapper of {@code physical}: a new one on each lease, which unwraps to the driver's connection. */
	private static Connection lease(OracleConnection physical) {
		return (Connection) Proxy.newProxyInstance(SessionTest.class.getClassLoader(), new Class<?>[] { Connection.class },
				(proxy, method, args) -> switch (method.getName()) {
					case "unwrap" -> physical;
					case "getMetaData" -> physical.getMetaData();
					default -> throw new UnsupportedOperationException(method.getName());
				});
	}

	/** The driver's connection, of driver {@code driver} and database {@code database}, counting its metadata reads. */
	private static OracleConnection physical(int driver, int database, AtomicInteger reads) {
		return physical(driver, database, reads, () -> {
			throw new UnsupportedOperationException("getStructAttrCsId");
		});
	}

	/** As above, its database's character set given by {@code charset}. */
	private static OracleConnection physical(int driver, int database, AtomicInteger reads,
			java.util.function.IntSupplier charset) {
		DatabaseMetaData metadata = (DatabaseMetaData) Proxy.newProxyInstance(SessionTest.class.getClassLoader(),
				new Class<?>[] { DatabaseMetaData.class }, (proxy, method, args) -> switch (method.getName()) {
					case "getDriverMajorVersion" -> driver;
					case "getDatabaseMajorVersion" -> database;
					default -> throw new UnsupportedOperationException(method.getName());
				});
		return (OracleConnection) Proxy.newProxyInstance(SessionTest.class.getClassLoader(),
				new Class<?>[] { OracleConnection.class }, (proxy, method, args) -> switch (method.getName()) {
					case "getMetaData" -> {
						reads.incrementAndGet();
						yield metadata;
					}
					case "getStructAttrCsId" -> (short) charset.getAsInt();
					case "unwrap" -> proxy;
					case "hashCode" -> System.identityHashCode(proxy);
					case "equals" -> proxy == args[0];
					default -> throw new UnsupportedOperationException(method.getName());
				});
	}
}
