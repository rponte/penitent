package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;

/**
 * A stub that returns a package RECORD with a {@code BOOLEAN} field (#557): the field is written as PL/SQL's
 * {@code TRUE}, {@code FALSE} or {@code NULL}, as an OBJECT's {@code BOOLEAN} attribute is on 23ai, and the call reads
 * it back. A RECORD's field types are not in {@code ALL_TYPE_ATTRS}, which an OBJECT's are.
 */
class StubRecordBooleanTest {

	record Flagged(Long id, Boolean active) {
	}

	@PlsqlPackage("SRB_PKG")
	interface Flags {
		@PlsqlRoutine("FLAGGED_OF")
		Flagged flaggedOf(BigDecimal id);
	}

	private static DataSource dataSource;

	private PlsqlMocks mocks;

	@BeforeAll
	static void startDatabase() {
		TestDatabase.execute(TestDatabase.pool(),
				"CREATE OR REPLACE PACKAGE srb_pkg AS TYPE flagged IS RECORD (id NUMBER, active BOOLEAN);"
						+ " FUNCTION flagged_of(p_id NUMBER) RETURN flagged; END;",
				"CREATE OR REPLACE PACKAGE BODY srb_pkg AS FUNCTION flagged_of(p_id NUMBER) RETURN flagged IS"
						+ " BEGIN RAISE_APPLICATION_ERROR(-20552, 'real'); END; END;");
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

	@Test
	@DisplayName("a RECORD's BOOLEAN field: true, false and null, written by the stub and read by the call")
	void record_boolean_field() {
		Flags mock = mocks.mock(Flags.class);
		when(mock.flaggedOf(BigDecimal.ONE)).thenReturn(new Flagged(1L, true));
		when(mock.flaggedOf(BigDecimal.valueOf(2))).thenReturn(new Flagged(2L, false));
		when(mock.flaggedOf(BigDecimal.TEN)).thenReturn(new Flagged(10L, null));

		Flags flags = PlsqlPackages.create(Flags.class, dataSource);
		assertThat(flags.flaggedOf(BigDecimal.ONE)).isEqualTo(new Flagged(1L, true));
		assertThat(flags.flaggedOf(BigDecimal.valueOf(2))).isEqualTo(new Flagged(2L, false));
		assertThat(flags.flaggedOf(BigDecimal.TEN)).isEqualTo(new Flagged(10L, null));
	}
}
