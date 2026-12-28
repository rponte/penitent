package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.verify;
import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.exception.PlsqlRoutineRaisedException;

/**
 * A stub matches by value, on every version, a RECORD with a {@code BOOLEAN} field and a package collection of
 * {@code BOOLEAN}, a {@code TABLE OF}, an {@code INDEX BY PLS_INTEGER} and an {@code INDEX BY VARCHAR2}, with
 * {@code TRUE}, {@code FALSE} and {@code NULL} each apart (#649). Before 23ai the dictionary names their
 * {@code BOOLEAN} {@code PL/SQL BOOLEAN}, which the mocks matched with {@code any()} only. A collection of
 * {@code BOOLEAN} goes through the driver with driver 23 or later, as a call sends it (#224); an
 * {@code INDEX BY VARCHAR2}'s through a block, with any driver. The real routines fail, so a test passes only through
 * the mock.
 */
class MatchBooleanCompositesTest {

	/** FREIGHT_BOOLEAN_FIELDS.FLAG_T. */
	record Flag(BigDecimal id, Boolean active) {
	}

	@PlsqlPackage("FREIGHT_BOOLEAN_FIELDS")
	interface Flags {
		BigDecimal takesFlag(Flag pFlag);

		BigDecimal takesList(List<Boolean> pFlags);

		BigDecimal takesById(Map<Integer, Boolean> pFlags);
	}

	@PlsqlPackage("FREIGHT_INDEX_BY_TEXT")
	interface ByText {
		BigDecimal takesFlags(Map<String, Boolean> pFlags);
	}

	private static DataSource dataSource;

	private PlsqlMocks mocks;

	@BeforeAll
	static void startDatabase() {
		dataSource = PlsqlMocks.wrap(TestDatabase.pool());
	}

	@BeforeEach
	void begin() {
		mocks = PlsqlMocks.on(dataSource);
		mocks.begin();
	}

	@AfterEach
	void end() {
		mocks.end();
	}

	/** Whether the driver sends a collection of BOOLEAN as it is: 23 or later (#224). */
	private static boolean sendsBooleanCollections() {
		try (java.sql.Connection connection = dataSource.getConnection()) {
			return connection.getMetaData().getDriverMajorVersion() >= 23;
		} catch (java.sql.SQLException e) {
			throw new IllegalStateException(e);
		}
	}

	private static void noStub(Runnable call) {
		assertThatThrownBy(call::run).isInstanceOfSatisfying(PlsqlRoutineRaisedException.class,
				e -> assertThat(e.getCode()).isEqualTo(20999));
	}

	private static Map<String, Boolean> byText(Boolean value) {
		Map<String, Boolean> map = new HashMap<>();
		map.put("SP", value);
		return map;
	}

	private static Map<Integer, Boolean> byId(Boolean value) {
		Map<Integer, Boolean> map = new HashMap<>();
		map.put(7, value);
		return map;
	}

	@Test
	@DisplayName("a RECORD's BOOLEAN field: TRUE, FALSE and NULL each apart")
	void record_field() {
		Flags mock = mocks.mock(Flags.class);
		when(mock.takesFlag(new Flag(BigDecimal.ONE, true))).thenReturn(BigDecimal.ONE);
		when(mock.takesFlag(new Flag(BigDecimal.ONE, false))).thenReturn(BigDecimal.ZERO);
		when(mock.takesFlag(new Flag(BigDecimal.ONE, null))).thenReturn(BigDecimal.TEN);
		Flags flags = PlsqlPackages.create(Flags.class, dataSource);

		assertThat(flags.takesFlag(new Flag(BigDecimal.ONE, true))).isEqualByComparingTo("1");
		assertThat(flags.takesFlag(new Flag(BigDecimal.ONE, false))).isEqualByComparingTo("0");
		assertThat(flags.takesFlag(new Flag(BigDecimal.ONE, null))).isEqualByComparingTo("10");
		noStub(() -> flags.takesFlag(new Flag(BigDecimal.TEN, true)));
		verify(mock).takesFlag(new Flag(BigDecimal.ONE, false));
	}

	@Test
	@DisplayName("an INDEX BY VARCHAR2 of BOOLEAN, with any driver: TRUE, FALSE and NULL each apart")
	void index_by_text() {
		ByText mock = mocks.mock(ByText.class);
		when(mock.takesFlags(byText(true))).thenReturn(BigDecimal.ONE);
		when(mock.takesFlags(byText(false))).thenReturn(BigDecimal.ZERO);
		when(mock.takesFlags(byText(null))).thenReturn(BigDecimal.TEN);
		ByText flags = PlsqlPackages.create(ByText.class, dataSource);

		assertThat(flags.takesFlags(byText(true))).isEqualByComparingTo("1");
		assertThat(flags.takesFlags(byText(false))).isEqualByComparingTo("0");
		assertThat(flags.takesFlags(byText(null))).isEqualByComparingTo("10");
		noStub(() -> flags.takesFlags(Map.of("RJ", true)));
	}

	@Test
	@DisplayName("a TABLE OF BOOLEAN and an INDEX BY PLS_INTEGER of them, with driver 23: TRUE, FALSE and NULL each"
			+ " apart")
	void collections() {
		if (!sendsBooleanCollections()) {
			return;
		}
		Flags mock = mocks.mock(Flags.class);
		when(mock.takesList(Arrays.asList(true, false, null))).thenReturn(BigDecimal.ONE);
		when(mock.takesList(Arrays.asList(false, true, null))).thenReturn(BigDecimal.ZERO);
		when(mock.takesById(byId(true))).thenReturn(BigDecimal.ONE);
		when(mock.takesById(byId(null))).thenReturn(BigDecimal.TEN);
		Flags flags = PlsqlPackages.create(Flags.class, dataSource);

		assertThat(flags.takesList(Arrays.asList(true, false, null))).isEqualByComparingTo("1");
		assertThat(flags.takesList(Arrays.asList(false, true, null))).isEqualByComparingTo("0");
		noStub(() -> flags.takesList(Arrays.asList(true, true, null)));
		assertThat(flags.takesById(byId(true))).isEqualByComparingTo("1");
		assertThat(flags.takesById(byId(null))).isEqualByComparingTo("10");
		noStub(() -> flags.takesById(byId(false)));
	}
}
