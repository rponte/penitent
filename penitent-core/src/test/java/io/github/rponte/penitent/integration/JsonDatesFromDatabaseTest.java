package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.zaxxer.hikari.HikariDataSource;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;

/**
 * A date the database writes into a {@code JSON} document, read into a {@code Map} (#199, #153): Oracle writes it as
 * an ISO 8601 text of its own, the same on a session in the United States in UTC and on a Brazilian one in Tokyo, and
 * Penitent hands it over as it is. A {@code TIMESTAMP WITH TIME ZONE} goes in in UTC, its offset and its region lost,
 * and an interval goes in as {@code null}, without a word: Oracle's, measured with drivers 19, 21 and 23.
 */
class JsonDatesFromDatabaseTest extends OracleIntegrationTest {

	@PlsqlPackage("JDB_PKG")
	interface Documents {
		Map<String, Object> dates();
	}

	@BeforeAll
	static void create() {
		assumeTrue(DATABASE_MAJOR_VERSION >= 21, "the JSON type exists only from Oracle 21c on");
		execute("CREATE OR REPLACE PACKAGE jdb_pkg AS FUNCTION dates RETURN JSON; END;",
				"CREATE OR REPLACE PACKAGE BODY jdb_pkg AS FUNCTION dates RETURN JSON IS BEGIN RETURN JSON_OBJECT("
						+ " 'date' VALUE TO_DATE('2026-11-28 13:45:07', 'YYYY-MM-DD HH24:MI:SS'),"
						+ " 'midnight' VALUE DATE '2026-11-28',"
						+ " 'timestamp' VALUE TIMESTAMP '2026-11-28 13:45:07.123456',"
						+ " 'offset' VALUE TIMESTAMP '2026-11-28 13:45:07 -03:00',"
						+ " 'region' VALUE TIMESTAMP '2026-11-28 13:45:07 America/Sao_Paulo',"
						+ " 'number' VALUE 1.5,"
						+ " 'daySecond' VALUE INTERVAL '1 02:03:04.5' DAY TO SECOND,"
						+ " 'yearMonth' VALUE INTERVAL '1-2' YEAR TO MONTH RETURNING JSON); END; END;");
	}

	@AfterAll
	static void drop() {
		if (DATABASE_MAJOR_VERSION >= 21) {
			execute("DROP PACKAGE jdb_pkg");
		}
	}

	private static void execute(String... statements) {
		try (Connection c = DATA_SOURCE.getConnection(); Statement s = c.createStatement()) {
			for (String sql : statements) {
				s.execute(sql);
			}
		} catch (SQLException e) {
			throw new IllegalStateException(e);
		}
	}

	private static HikariDataSource pool(String initSql) {
		HikariDataSource pool = newPool();
		pool.setMaximumPoolSize(2);
		pool.setConnectionInitSql(initSql);
		return pool;
	}

	@Test
	@DisplayName("a date the database writes into a document: Oracle's ISO 8601, the same on every session")
	void the_same_on_every_session() {
		Map<String, Object> expected = new LinkedHashMap<>();
		expected.put("date", "2026-11-28T13:45:07");
		expected.put("midnight", "2026-11-28T00:00:00");
		expected.put("timestamp", "2026-11-28T13:45:07.123456");
		// in UTC: the offset and the region are not in the document
		expected.put("offset", "2026-11-28T16:45:07.000000Z");
		expected.put("region", "2026-11-28T16:45:07.000000Z");
		expected.put("number", new BigDecimal("1.5"));
		// an interval does not go into the document: Oracle writes null, without a word
		expected.put("daySecond", null);
		expected.put("yearMonth", null);

		try (HikariDataSource unitedStates = pool("ALTER SESSION SET NLS_TERRITORY = 'AMERICA' NLS_LANGUAGE = 'AMERICAN'"
				+ " TIME_ZONE = 'UTC'");
				HikariDataSource brazil = pool("ALTER SESSION SET NLS_TERRITORY = 'BRAZIL'"
						+ " NLS_LANGUAGE = 'BRAZILIAN PORTUGUESE' TIME_ZONE = 'Asia/Tokyo'")) {
			for (HikariDataSource session : List.of(unitedStates, brazil)) {
				assertThat(PlsqlPackages.create(Documents.class, session).dates()).containsExactlyEntriesOf(expected);
			}
		}
	}
}
