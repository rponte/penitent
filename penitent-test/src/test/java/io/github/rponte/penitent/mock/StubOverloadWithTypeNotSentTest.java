package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.eq;
import static io.github.rponte.penitent.mock.PlsqlMocks.verify;
import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;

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
 * A stub of a routine overloaded with a version for a {@code BFILE}, a type Penitent does not send (#281): the
 * stub, like the call, goes to the {@code CLOB} or {@code BLOB} version, and the {@code BFILE} one stays real.
 */
class StubOverloadWithTypeNotSentTest {

	@PlsqlPackage("SNS_PKG")
	interface Lobs {
		@PlsqlRoutine("SIZE_OF") long sizeOf(String text);

		@PlsqlRoutine("SIZE_OF") long sizeOf(byte[] data);
	}

	private static DataSource dataSource;

	private PlsqlMocks mocks;
	private Lobs lobs;

	@BeforeAll
	static void startDatabase() {
		TestDatabase.execute(TestDatabase.pool(),
				// a name for each parameter, as DBMS_LOB has: the mocks tell overloads apart by their names
				"CREATE OR REPLACE PACKAGE sns_pkg AS FUNCTION size_of(p_text CLOB) RETURN NUMBER;"
						+ " FUNCTION size_of(p_data BLOB) RETURN NUMBER;"
						+ " FUNCTION size_of(p_file BFILE) RETURN NUMBER; END;",
				"CREATE OR REPLACE PACKAGE BODY sns_pkg AS"
						+ " FUNCTION size_of(p_text CLOB) RETURN NUMBER IS BEGIN RAISE PROGRAM_ERROR; END;"
						+ " FUNCTION size_of(p_data BLOB) RETURN NUMBER IS BEGIN RAISE PROGRAM_ERROR; END;"
						+ " FUNCTION size_of(p_file BFILE) RETURN NUMBER IS BEGIN RETURN -1; END; END;");
		dataSource = PlsqlMocks.wrap(TestDatabase.pool());
	}

	@BeforeEach
	void begin() {
		mocks = PlsqlMocks.on(dataSource);
		mocks.begin();
		lobs = PlsqlPackages.create(Lobs.class, dataSource);
	}

	@AfterEach
	void end() {
		mocks.end();
	}

	@Test
	@DisplayName("a text stubs the CLOB version and bytes the BLOB one, matched and verified")
	void stubs_the_version_meant() {
		Lobs mock = mocks.mock(Lobs.class);
		when(mock.sizeOf(eq("abc"))).thenReturn(3L);
		when(mock.sizeOf(eq(new byte[] { 1, 2 }))).thenReturn(2L);

		assertThat(lobs.sizeOf("abc")).isEqualTo(3);
		assertThat(lobs.sizeOf(new byte[] { 1, 2 })).isEqualTo(2);
		verify(mock).sizeOf(eq("abc"));
		verify(mock).sizeOf(eq(new byte[] { 1, 2 }));
	}
}
