package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.ThrowingSupplier;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.exception.PlsqlExecutionException;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * What a synonym's target, or a database link, that changes while the application runs does to a proxy (#75): a
 * package dropped and created again behind its synonym, and a link whose database stops answering and answers again.
 * Each connection here is a session of its own, closed after use, so that no session keeps a link open from before.
 */
class ChangesWhileRunningTest extends OracleIntegrationTest {

	/** A session of its own for each connection, as a pool's would be after the link changed. */
	private static final DataSource FRESH_SESSIONS = (DataSource) Proxy.newProxyInstance(
			DataSource.class.getClassLoader(), new Class<?>[] { DataSource.class }, (proxy, method, args) -> switch (method
					.getName()) {
				case "getConnection" -> connectionAs(OracleUnderTest.USER);
				case "isWrapperFor" -> false;
				case "getLoginTimeout" -> 0;
				case "hashCode" -> System.identityHashCode(proxy);
				case "equals" -> proxy == args[0];
				case "toString" -> "fresh sessions";
				default -> throw new UnsupportedOperationException(method.getName());
			});

	private static void sql(String... statements) throws SQLException {
		try (Connection connection = connectionAs(OracleUnderTest.USER);
				Statement statement = connection.createStatement()) {
			for (String sql : statements) {
				statement.execute(sql);
			}
		}
	}

	private static void dropQuietly(String sql) {
		try {
			sql(sql);
		} catch (SQLException ignored) {
			// not there
		}
	}

	private static String refusal(ThrowingSupplier<?> call) {
		Throwable thrown = catchThrowable(() -> call.get());
		assertThat(thrown).isInstanceOf(PlsqlMappingException.class);
		return thrown.getMessage();
	}

	@Nested
	@DisplayName("A package dropped behind its synonym, and created again")
	class Dropped {

		@PlsqlPackage("WR_PKG_SYN")
		interface Through {
			BigDecimal answer();
		}

		private static final String PACKAGE = "create or replace package wr_pkg as function answer return number; end;";

		private static String body(int answer) {
			return "create or replace package body wr_pkg as function answer return number is begin return " + answer
					+ "; end; end;";
		}

		@AfterEach
		void drop() {
			dropQuietly("drop package wr_pkg");
			dropQuietly("drop synonym wr_pkg_syn");
		}

		@Test
		@DisplayName("a proxy that called it fails as Oracle does; a new one is refused naming the target; back, both"
				+ " call it")
		void dropped_and_back() throws SQLException {
			sql(PACKAGE, body(1), "create or replace synonym wr_pkg_syn for wr_pkg");
			Through running = PlsqlPackages.create(Through.class, DATA_SOURCE);
			assertThat(running.answer()).isEqualByComparingTo("1");

			sql("drop package wr_pkg");
			assertThatThrownBy(running::answer).isInstanceOf(PlsqlExecutionException.class);
			Through fresh = PlsqlPackages.create(Through.class, DATA_SOURCE);
			assertThat(refusal(fresh::answer)).contains("package WR_PKG_SYN is a synonym of PENITENT_IT_CORE.WR_PKG,"
					+ " which is not a package this user may use");
			assertThatThrownBy(() -> PlsqlPackages.validate(PlsqlPackages.create(Through.class, DATA_SOURCE)))
					.hasMessageContaining("package WR_PKG_SYN is a synonym of PENITENT_IT_CORE.WR_PKG");

			sql(PACKAGE, body(2));
			assertThat(running.answer()).isEqualByComparingTo("2");
			assertThat(fresh.answer()).isEqualByComparingTo("2");
		}
	}

	/**
	 * A link to this same database, as another user, which the Oracle Free and XE images allow: down is the same link
	 * made again to a port nothing listens on.
	 */
	@Nested
	@DisplayName("A link whose database stops answering, and answers again")
	class LinkDown {

		@PlsqlPackage("WR_REMOTE_SYN")
		interface Remote {
			BigDecimal constant();
		}

		@PlsqlPackage("WR_REMOTE_GONE_SYN")
		interface RemoteGone {
			BigDecimal constant();
		}

		interface WayOut {
			@PlsqlBlock("begin :result := wr_remote_syn.constant; end;")
			BigDecimal constant();
		}

		private static final String REFUSED = "package WR_REMOTE_SYN is a synonym of"
				+ " PENITENT_IT_CORE_OWNER.FIXTURE_OF_OWNER in the database of link WR_LINK, which Penitent does not"
				+ " follow";

		private void link(boolean up) throws SQLException {
			assumeTrue(DATABASE_IMAGE.startsWith("gvenzl/"), "a link to the same database, on Oracle Free and XE");
			try (Connection admin = adminConnection(); Statement statement = admin.createStatement()) {
				statement.execute("GRANT CREATE DATABASE LINK TO " + OracleUnderTest.USER);
			}
			String service;
			try (Connection connection = connectionAs(OracleUnderTest.USER)) {
				service = connection.getMetaData().getURL().replaceAll(".*/", "");
			}
			dropQuietly("drop database link wr_link");
			sql("create database link wr_link connect to penitent_it_core_owner identified by \""
					+ OracleUnderTest.PASSWORD + "\" using '//localhost:" + (up ? "1521/" + service : "1599/nothing")
					+ "'", "create or replace synonym wr_remote_syn for penitent_it_core_owner.fixture_of_owner@wr_link");
		}

		@AfterEach
		void drop() {
			dropQuietly("drop synonym wr_remote_syn");
			dropQuietly("drop synonym wr_remote_gone_syn");
			dropQuietly("drop database link wr_link");
		}

		@Test
		@DisplayName("refused alike, up and down, by a proxy that was refused before and by a new one")
		void refused_alike() throws SQLException {
			link(true);
			Remote before = PlsqlPackages.create(Remote.class, FRESH_SESSIONS);
			assertThat(refusal(before::constant)).contains(REFUSED);

			link(false);
			assertThat(refusal(before::constant)).contains(REFUSED);
			assertThat(refusal(PlsqlPackages.create(Remote.class, FRESH_SESSIONS)::constant)).contains(REFUSED);

			link(true);
			assertThat(refusal(PlsqlPackages.create(Remote.class, FRESH_SESSIONS)::constant)).contains(REFUSED);
			assertThat(refusal(before::constant)).contains(REFUSED);
		}

		@Test
		@DisplayName("a block through the link fails as Oracle does while it is down, and works once it is back")
		void block_way_out() throws SQLException {
			link(true);
			WayOut wayOut = PlsqlPackages.create(WayOut.class, FRESH_SESSIONS);
			assertThat(wayOut.constant()).isEqualByComparingTo("42");

			link(false);
			assertThatThrownBy(wayOut::constant).isInstanceOf(PlsqlExecutionException.class);

			link(true);
			assertThat(wayOut.constant()).isEqualByComparingTo("42");
		}

		@Test
		@DisplayName("an object the other database drops: refused alike, the link up")
		void remote_object_dropped() throws SQLException {
			link(true);
			try (Connection admin = adminConnection(); Statement statement = admin.createStatement()) {
				statement.execute("create or replace package penitent_it_core_owner.wr_gone_pkg as"
						+ " function constant return number; end;");
			}
			sql("create or replace synonym wr_remote_gone_syn for penitent_it_core_owner.wr_gone_pkg@wr_link");
			String gone = "package WR_REMOTE_GONE_SYN is a synonym of PENITENT_IT_CORE_OWNER.WR_GONE_PKG in the"
					+ " database of link WR_LINK";
			assertThat(refusal(PlsqlPackages.create(RemoteGone.class, FRESH_SESSIONS)::constant)).contains(gone);

			try (Connection admin = adminConnection(); Statement statement = admin.createStatement()) {
				statement.execute("drop package penitent_it_core_owner.wr_gone_pkg");
			}
			assertThat(refusal(PlsqlPackages.create(RemoteGone.class, FRESH_SESSIONS)::constant)).contains(gone);
		}
	}
}
