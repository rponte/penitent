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

import io.github.rponte.penitent.PlsqlBoolean;
import io.github.rponte.penitent.PlsqlBoolean.NullAs;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;

/**
 * A stub of a flag declared with {@code @PlsqlBoolean} (#197): it writes the declared literals, a {@code null} as
 * {@code NULL}, and a call reads that {@code NULL} as {@code nullAs} says. The real routine fails.
 */
class StubBooleanNullAsTest {

	@PlsqlPackage("SBN_PKG")
	interface Flags {
		@PlsqlRoutine("ACTIVE_OF") @PlsqlBoolean(trueValue = "S", falseValue = "N", nullAs = NullAs.FALSE)
		Boolean activeOf(BigDecimal pId);

		@PlsqlRoutine("ACTIVE_OF") @PlsqlBoolean(trueValue = "S", falseValue = "N")
		Boolean strictActiveOf(BigDecimal pId);
	}

	private static DataSource dataSource;

	private PlsqlMocks mocks;
	private Flags flags;

	@BeforeAll
	static void startDatabase() {
		TestDatabase.execute(TestDatabase.pool(),
				"CREATE OR REPLACE PACKAGE sbn_pkg AS FUNCTION active_of(p_id NUMBER) RETURN VARCHAR2; END;",
				"CREATE OR REPLACE PACKAGE BODY sbn_pkg AS"
						+ " FUNCTION active_of(p_id NUMBER) RETURN VARCHAR2 IS BEGIN RAISE PROGRAM_ERROR; END; END;");
		dataSource = PlsqlMocks.wrap(TestDatabase.pool());
	}

	@BeforeEach
	void begin() {
		mocks = PlsqlMocks.on(dataSource);
		mocks.begin();
		flags = PlsqlPackages.create(Flags.class, dataSource);
	}

	@AfterEach
	void end() {
		mocks.end();
	}

	@Test
	@DisplayName("a stub returns true and null: written as 'S' and NULL, and NULL read as nullAs says")
	void null_as() {
		Flags mock = mocks.mock(Flags.class);
		when(mock.activeOf(BigDecimal.ONE)).thenReturn(true);
		when(mock.activeOf(BigDecimal.TEN)).thenReturn(null);

		assertThat(flags.activeOf(BigDecimal.ONE)).isTrue();
		assertThat(flags.activeOf(BigDecimal.TEN)).isFalse();
		assertThat(flags.strictActiveOf(BigDecimal.TEN)).isNull();
	}
}
