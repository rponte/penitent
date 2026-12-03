package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.any;
import static io.github.rponte.penitent.mock.PlsqlMocks.doNothing;
import static io.github.rponte.penitent.mock.PlsqlMocks.eq;
import static io.github.rponte.penitent.mock.PlsqlMocks.never;
import static io.github.rponte.penitent.mock.PlsqlMocks.out;
import static io.github.rponte.penitent.mock.PlsqlMocks.times;
import static io.github.rponte.penitent.mock.PlsqlMocks.verify;
import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.PlsqlType;

/**
 * Stubs of overloads whose versions have the same parameter names and differ only in their types (#288), as PL/SQL
 * allows: each version's stub is its own, matched, counted and verified apart, and a version not stubbed stays real.
 * Among them, versions that differ only in a collection, which {@code @PlsqlType} on the parameter chooses (#285).
 */
class StubOverloadsBySameNamesTest {

	@PlsqlPackage("SOS_PKG")
	interface Same {
		@PlsqlRoutine("SIZE_OF") BigDecimal sizeOf(String pValue);

		@PlsqlRoutine("SIZE_OF") BigDecimal sizeOf(byte[] pValue);

		@PlsqlRoutine("WHICH") String which(BigDecimal pValue);

		@PlsqlRoutine("WHICH") String which(String pValue);

		@PlsqlRoutine("WHICH") String which(LocalDate pValue);

		@PlsqlRoutine("BY_SUBTYPE") String bySubtype(BigDecimal pValue);

		@PlsqlRoutine("BY_SUBTYPE") String bySubtype(String pValue);

		@PlsqlRoutine("BY_COLUMN") String byColumn(BigDecimal pValue);

		@PlsqlRoutine("BY_COLUMN") String byColumn(byte[] pValue);

		@PlsqlRoutine("COUNT_OF")
		BigDecimal countTable(@PlsqlType("SOS_PKG.NAME_LIST_T") List<String> pNames);

		@PlsqlRoutine("COUNT_OF")
		BigDecimal countVarray(@PlsqlType("SOS_NAMES_T") List<String> pNames);

		@PlsqlRoutine("FILL")
		void fillTable(@PlsqlType("SOS_PKG.NAME_LIST_T") PlsqlOut<List<String>> pNames);

		@PlsqlRoutine("FILL")
		void fillVarray(@PlsqlType("SOS_NAMES_T") PlsqlOut<List<String>> pNames);
	}

	private static DataSource dataSource;

	private PlsqlMocks mocks;
	private Same same;

	@BeforeAll
	static void startDatabase() {
		TestDatabase.execute(TestDatabase.pool(),
				"CREATE TABLE sos_items (id NUMBER)",
				"CREATE OR REPLACE TYPE sos_names_t AS VARRAY(10) OF VARCHAR2(60)",
				"CREATE OR REPLACE PACKAGE sos_pkg AS"
						+ " SUBTYPE money_t IS NUMBER;"
						+ " TYPE name_list_t IS TABLE OF VARCHAR2(60);"
						+ " FUNCTION size_of(p_value CLOB) RETURN NUMBER;"
						+ " FUNCTION size_of(p_value BLOB) RETURN NUMBER;"
						+ " FUNCTION which(p_value NUMBER) RETURN VARCHAR2;"
						+ " FUNCTION which(p_value VARCHAR2) RETURN VARCHAR2;"
						+ " FUNCTION which(p_value DATE) RETURN VARCHAR2;"
						+ " FUNCTION by_subtype(p_value money_t) RETURN VARCHAR2;"
						+ " FUNCTION by_subtype(p_value VARCHAR2) RETURN VARCHAR2;"
						+ " FUNCTION by_column(p_value sos_items.id%TYPE) RETURN VARCHAR2;"
						+ " FUNCTION by_column(p_value BLOB) RETURN VARCHAR2;"
						+ " FUNCTION count_of(p_names name_list_t) RETURN NUMBER;"
						+ " FUNCTION count_of(p_names sos_names_t) RETURN NUMBER;"
						+ " PROCEDURE fill(p_names OUT name_list_t);"
						+ " PROCEDURE fill(p_names OUT sos_names_t); END;",
				// the body declares them in another order than the spec, as a body may
				"CREATE OR REPLACE PACKAGE BODY sos_pkg AS"
						+ " FUNCTION size_of(p_value BLOB) RETURN NUMBER IS BEGIN RETURN -2; END;"
						+ " FUNCTION size_of(p_value CLOB) RETURN NUMBER IS BEGIN RETURN -1; END;"
						+ " FUNCTION which(p_value DATE) RETURN VARCHAR2 IS BEGIN RETURN 'real DATE'; END;"
						+ " FUNCTION which(p_value VARCHAR2) RETURN VARCHAR2 IS BEGIN RETURN 'real VARCHAR2'; END;"
						+ " FUNCTION which(p_value NUMBER) RETURN VARCHAR2 IS BEGIN RETURN 'real NUMBER'; END;"
						+ " FUNCTION by_subtype(p_value VARCHAR2) RETURN VARCHAR2 IS BEGIN RETURN 'real text'; END;"
						+ " FUNCTION by_subtype(p_value money_t) RETURN VARCHAR2 IS BEGIN RETURN 'real money'; END;"
						+ " FUNCTION by_column(p_value BLOB) RETURN VARCHAR2 IS BEGIN RETURN 'real BLOB'; END;"
						+ " FUNCTION by_column(p_value sos_items.id%TYPE) RETURN VARCHAR2 IS"
						+ " BEGIN RETURN 'real column'; END;"
						+ " FUNCTION count_of(p_names sos_names_t) RETURN NUMBER IS BEGIN RETURN -20; END;"
						+ " FUNCTION count_of(p_names name_list_t) RETURN NUMBER IS BEGIN RETURN -10; END;"
						+ " PROCEDURE fill(p_names OUT sos_names_t) IS BEGIN p_names := sos_names_t('real'); END;"
						+ " PROCEDURE fill(p_names OUT name_list_t) IS BEGIN p_names := name_list_t('real'); END;"
						+ " END;");
		dataSource = PlsqlMocks.wrap(TestDatabase.pool());
	}

	@BeforeEach
	void begin() {
		mocks = PlsqlMocks.on(dataSource);
		mocks.begin();
		same = PlsqlPackages.create(Same.class, dataSource);
	}

	@AfterEach
	void end() {
		mocks.end();
	}

	@Test
	@DisplayName("a CLOB's and a BLOB's version: each its own stub, counted apart")
	void lobs() {
		Same mock = mocks.mock(Same.class);
		when(mock.sizeOf(eq("abc"))).thenReturn(BigDecimal.valueOf(3));
		when(mock.sizeOf(eq(new byte[] { 1, 2 }))).thenReturn(BigDecimal.valueOf(2));

		assertThat(same.sizeOf("abc")).isEqualByComparingTo("3");
		assertThat(same.sizeOf(new byte[] { 1, 2 })).isEqualByComparingTo("2");
		assertThat(same.sizeOf(new byte[] { 1, 2 })).isEqualByComparingTo("2");
		verify(mock, times(1)).sizeOf(eq("abc"));
		verify(mock, times(2)).sizeOf(eq(new byte[] { 1, 2 }));
	}

	@Test
	@DisplayName("one version stubbed, the others stay real")
	void the_others_stay_real() {
		Same mock = mocks.mock(Same.class);
		when(mock.which(eq("a"))).thenReturn("stubbed VARCHAR2");

		assertThat(same.which("a")).isEqualTo("stubbed VARCHAR2");
		assertThat(same.which(BigDecimal.ONE)).isEqualTo("real NUMBER");
		assertThat(same.which(LocalDate.parse("2026-12-03"))).isEqualTo("real DATE");
		verify(mock).which(eq("a"));
	}

	@Test
	@DisplayName("each of three versions stubbed, a body that declares them in another order")
	void three_versions() {
		Same mock = mocks.mock(Same.class);
		when(mock.which(eq(BigDecimal.ONE))).thenReturn("stubbed NUMBER");
		when(mock.which(eq("a"))).thenReturn("stubbed VARCHAR2");
		when(mock.which(eq(LocalDate.parse("2026-12-03")))).thenReturn("stubbed DATE");

		assertThat(same.which(BigDecimal.ONE)).isEqualTo("stubbed NUMBER");
		assertThat(same.which("a")).isEqualTo("stubbed VARCHAR2");
		assertThat(same.which(LocalDate.parse("2026-12-03"))).isEqualTo("stubbed DATE");
		verify(mock, never()).which(eq(BigDecimal.TEN));
	}

	@Test
	@DisplayName("a SUBTYPE and a %TYPE, which the body's text cannot tell: the other version's type excludes it")
	void subtype_and_column_type() {
		Same mock = mocks.mock(Same.class);
		when(mock.bySubtype(eq(BigDecimal.ONE))).thenReturn("stubbed money");
		when(mock.byColumn(eq(BigDecimal.ONE))).thenReturn("stubbed column");

		assertThat(same.bySubtype(BigDecimal.ONE)).isEqualTo("stubbed money");
		assertThat(same.bySubtype("a")).isEqualTo("real text");
		assertThat(same.byColumn(BigDecimal.ONE)).isEqualTo("stubbed column");
		assertThat(same.byColumn(new byte[] { 1 })).isEqualTo("real BLOB");
	}

	@Test
	@DisplayName("a package's collection or a SQL VARRAY, chosen by @PlsqlType, as IN and as OUT")
	void collections_chosen_by_plsql_type() {
		Same mock = mocks.mock(Same.class);
		when(mock.countVarray(any())).thenReturn(BigDecimal.valueOf(2));
		doNothing().when(mock).fillTable(out(List.of("stubbed")));

		assertThat(same.countVarray(List.of("a", "b"))).isEqualByComparingTo("2");
		assertThat(same.countTable(List.of("a"))).isEqualByComparingTo("-10");
		PlsqlOut<List<String>> names = new PlsqlOut<>();
		same.fillTable(names);
		assertThat(names.get()).containsExactly("stubbed");
		same.fillVarray(names);
		assertThat(names.get()).containsExactly("real");
		// the TABLE's version has no stub, and records nothing: only the VARRAY's calls are counted
		verify(mock).countVarray(any());
	}
}
