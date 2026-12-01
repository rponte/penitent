package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A {@code NULL} collection is {@code null} on every path, as Oracle holds it (#213): Oracle tells it from an empty one,
 * {@code x IS NULL} against {@code x.COUNT = 0}, and {@code x.COUNT} fails with {@code ORA-06531} on a {@code NULL}
 * one. A return value, an {@code OUT}, an {@code IN OUT} and a block's {@code :result} read it as an empty list,
 * where an attribute, a field, a {@code %ROWTYPE}'s column and an element read it as {@code null}, and an
 * {@code IN OUT} sent {@code null} came back empty. {@code Optional<List<T>>}, as a return value, is the way without
 * {@code null}: empty for {@code NULL}, and holding an empty list for an empty collection.
 */
class NullCollectionTest extends OracleIntegrationTest {

	public record Holder(Long id, List<String> tags) {
	}

	@PlsqlPackage("NCL_PKG")
	interface Collections {
		@PlsqlRoutine("LIST_OF") List<String> listOf(String which);
		@PlsqlRoutine("VARRAY_OF") List<String> varrayOf(String which);
		@PlsqlRoutine("LIST_OF") Optional<List<String>> optionalOf(String which);
		@PlsqlRoutine("LIST_OUT") void listOut(String which, PlsqlOut<List<String>> list);
		@PlsqlRoutine("LIST_INOUT") void listInOut(PlsqlOut<List<String>> list);
		@PlsqlRoutine("LIST_SET") void listSet(String which, PlsqlOut<List<String>> list);
		@PlsqlRoutine("INDEX_BY_OUT") void indexByOut(PlsqlOut<List<String>> list);
		@PlsqlRoutine("HOLDER_OF") Holder holderOf(String which);
		@PlsqlRoutine("REC_OF") Holder recOf(String which);
		@PlsqlRoutine("ROW_OF") Holder rowOf(Long id);
		@PlsqlRoutine("LISTS_OF") List<List<String>> listsOf();
		@PlsqlRoutine("SENT") String sent(List<String> list);
		@PlsqlRoutine("HOLDER_SENT") String holderSent(Holder holder);
	}

	@PlsqlPackage("NCL_PKG")
	interface OptionalOut {
		@PlsqlRoutine("LIST_OUT") void listOut(String which, PlsqlOut<Optional<List<String>>> list);
	}

	interface Blocks {
		@PlsqlBlock(value = "begin :result := ncl_pkg.list_of(:which); end;", resultType = "NCL_LIST_T")
		List<String> result(String which);

		@PlsqlBlock(value = "begin :result := ncl_pkg.list_of(:which); end;", resultType = "NCL_LIST_T")
		Optional<List<String>> optionalResult(String which);
	}

	@BeforeAll
	static void create() throws SQLException {
		execute("CREATE TYPE ncl_list_t AS TABLE OF VARCHAR2(30)", "CREATE TYPE ncl_varray_t AS VARRAY(10) OF VARCHAR2(30)",
				"CREATE TYPE ncl_lists_t AS TABLE OF ncl_list_t",
				"CREATE TYPE ncl_holder_t AS OBJECT (id NUMBER, tags ncl_list_t)",
				"CREATE TABLE ncl_t (id NUMBER, tags ncl_list_t) NESTED TABLE tags STORE AS ncl_t_tags",
				"INSERT INTO ncl_t VALUES (1, NULL)", "INSERT INTO ncl_t VALUES (2, ncl_list_t())",
				"CREATE OR REPLACE PACKAGE ncl_pkg AS TYPE rec IS RECORD (id NUMBER, tags ncl_list_t);"
						+ " TYPE by_index IS TABLE OF VARCHAR2(30) INDEX BY PLS_INTEGER;"
						+ " FUNCTION list_of(which VARCHAR2) RETURN ncl_list_t;"
						+ " FUNCTION varray_of(which VARCHAR2) RETURN ncl_varray_t;"
						+ " PROCEDURE list_out(which VARCHAR2, p_list OUT ncl_list_t);"
						+ " PROCEDURE list_inout(p_list IN OUT ncl_list_t);"
						+ " PROCEDURE list_set(which VARCHAR2, p_list IN OUT ncl_list_t);"
						+ " PROCEDURE index_by_out(p_list OUT by_index);"
						+ " FUNCTION holder_of(which VARCHAR2) RETURN ncl_holder_t; FUNCTION rec_of(which VARCHAR2) RETURN rec;"
						+ " FUNCTION row_of(p_id NUMBER) RETURN ncl_t%ROWTYPE; FUNCTION lists_of RETURN ncl_lists_t;"
						+ " FUNCTION sent(p_list ncl_list_t) RETURN VARCHAR2;"
						+ " FUNCTION holder_sent(p_holder ncl_holder_t) RETURN VARCHAR2; END;",
				"CREATE OR REPLACE PACKAGE BODY ncl_pkg AS"
						+ " FUNCTION l(which VARCHAR2) RETURN ncl_list_t IS BEGIN RETURN CASE which WHEN 'null' THEN NULL"
						+ " WHEN 'empty' THEN ncl_list_t() ELSE ncl_list_t('a') END; END;"
						+ " FUNCTION list_of(which VARCHAR2) RETURN ncl_list_t IS BEGIN RETURN l(which); END;"
						+ " FUNCTION varray_of(which VARCHAR2) RETURN ncl_varray_t IS BEGIN RETURN CASE which"
						+ " WHEN 'null' THEN NULL WHEN 'empty' THEN ncl_varray_t() ELSE ncl_varray_t('a') END; END;"
						+ " PROCEDURE list_out(which VARCHAR2, p_list OUT ncl_list_t) IS BEGIN p_list := l(which); END;"
						+ " PROCEDURE list_inout(p_list IN OUT ncl_list_t) IS BEGIN NULL; END;"
						+ " PROCEDURE list_set(which VARCHAR2, p_list IN OUT ncl_list_t) IS BEGIN p_list := l(which); END;"
						+ " PROCEDURE index_by_out(p_list OUT by_index) IS BEGIN NULL; END;"
						+ " FUNCTION holder_of(which VARCHAR2) RETURN ncl_holder_t IS BEGIN"
						+ " RETURN ncl_holder_t(1, l(which)); END;"
						+ " FUNCTION rec_of(which VARCHAR2) RETURN rec IS r rec; BEGIN r.id := 1; r.tags := l(which);"
						+ " RETURN r; END;"
						+ " FUNCTION row_of(p_id NUMBER) RETURN ncl_t%ROWTYPE IS r ncl_t%ROWTYPE; BEGIN"
						+ " SELECT * INTO r FROM ncl_t WHERE id = p_id; RETURN r; END;"
						+ " FUNCTION lists_of RETURN ncl_lists_t IS BEGIN"
						+ " RETURN ncl_lists_t(NULL, ncl_list_t(), ncl_list_t('a')); END;"
						+ " FUNCTION d(p ncl_list_t) RETURN VARCHAR2 IS BEGIN"
						+ " RETURN CASE WHEN p IS NULL THEN 'NULL' ELSE 'COUNT=' || p.COUNT END; END;"
						+ " FUNCTION sent(p_list ncl_list_t) RETURN VARCHAR2 IS BEGIN RETURN d(p_list); END;"
						+ " FUNCTION holder_sent(p_holder ncl_holder_t) RETURN VARCHAR2 IS BEGIN"
						+ " RETURN d(p_holder.tags); END; END;");
	}

	@AfterAll
	static void drop() throws SQLException {
		execute("DROP PACKAGE ncl_pkg", "DROP TABLE ncl_t", "DROP TYPE ncl_holder_t", "DROP TYPE ncl_lists_t",
				"DROP TYPE ncl_varray_t", "DROP TYPE ncl_list_t");
	}

	private static void execute(String... statements) throws SQLException {
		try (Connection c = DATA_SOURCE.getConnection(); Statement s = c.createStatement()) {
			for (String sql : statements) {
				s.execute(sql);
			}
		}
	}

	private final Collections collections = pkg(Collections.class);

	@Test
	@DisplayName("a return value, a nested table and a VARRAY: NULL as null, empty as an empty list")
	void return_value() {
		assertThat(collections.listOf("null")).isNull();
		assertThat(collections.listOf("empty")).isEmpty();
		assertThat(collections.listOf("one")).containsExactly("a");
		assertThat(collections.varrayOf("null")).isNull();
		assertThat(collections.varrayOf("empty")).isEmpty();
		assertThat(collections.varrayOf("one")).containsExactly("a");
	}

	@Test
	@DisplayName("Optional<List<T>> as a return value: empty for NULL, holding an empty list for an empty collection")
	void optional_return_value() {
		assertThat(collections.optionalOf("null")).isEmpty();
		assertThat(collections.optionalOf("empty")).contains(List.of());
		assertThat(collections.optionalOf("one")).contains(List.of("a"));
	}

	@Test
	@DisplayName("an OUT: NULL as null, empty as an empty list")
	void out() {
		PlsqlOut<List<String>> list = new PlsqlOut<>();
		collections.listOut("null", list);
		assertThat(list.get()).isNull();
		collections.listOut("empty", list);
		assertThat(list.get()).isEmpty();
	}

	@Test
	@DisplayName("an IN OUT: null sent and left comes back null, an empty one empty; set to NULL comes back null")
	void in_out() {
		PlsqlOut<List<String>> sentNull = PlsqlOut.of(null);
		collections.listInOut(sentNull);
		assertThat(sentNull.get()).isNull();
		PlsqlOut<List<String>> sentEmpty = PlsqlOut.of(List.of());
		collections.listInOut(sentEmpty);
		assertThat(sentEmpty.get()).isEmpty();
		PlsqlOut<List<String>> setToNull = PlsqlOut.of(List.of("x"));
		collections.listSet("null", setToNull);
		assertThat(setToNull.get()).isNull();
	}

	@Test
	@DisplayName("an INDEX BY OUT, which Oracle never holds as NULL: an empty list when left")
	void index_by() {
		PlsqlOut<List<String>> list = new PlsqlOut<>();
		collections.indexByOut(list);
		assertThat(list.get()).isEmpty();
	}

	@Test
	@DisplayName("a block's :result of a collection, as a List and as an Optional")
	void block_result() {
		Blocks blocks = PlsqlPackages.create(Blocks.class, DATA_SOURCE);
		assertThat(blocks.result("null")).isNull();
		assertThat(blocks.result("empty")).isEmpty();
		assertThat(blocks.optionalResult("null")).isEmpty();
		assertThat(blocks.optionalResult("empty")).contains(List.of());
	}

	@Test
	@DisplayName("inside another value, as before: an attribute, a field, a %ROWTYPE's column and an element")
	void inside_another_value() {
		assertThat(collections.holderOf("null").tags()).isNull();
		assertThat(collections.holderOf("empty").tags()).isEmpty();
		assertThat(collections.recOf("null").tags()).isNull();
		assertThat(collections.recOf("empty").tags()).isEmpty();
		assertThat(collections.rowOf(1L).tags()).isNull();
		assertThat(collections.rowOf(2L).tags()).isEmpty();
		assertThat(collections.listsOf()).containsExactly(null, List.of(), List.of("a"));
	}

	@Test
	@DisplayName("sent, as before: null as NULL, an empty list as an empty collection")
	void sent() {
		assertThat(collections.sent(null)).isEqualTo("NULL");
		assertThat(collections.sent(List.of())).isEqualTo("COUNT=0");
		assertThat(collections.holderSent(new Holder(1L, null))).isEqualTo("NULL");
		assertThat(collections.holderSent(new Holder(1L, List.of()))).isEqualTo("COUNT=0");
	}

	@Test
	@DisplayName("a read and sent back is what the database held: NULL stays NULL, empty stays empty")
	void round_trip() {
		assertThat(collections.sent(collections.listOf("null"))).isEqualTo("NULL");
		assertThat(collections.sent(collections.listOf("empty"))).isEqualTo("COUNT=0");
	}

	@Test
	@DisplayName("an OUT and an IN OUT read with PlsqlOut's helpers: NULL not present, an empty list present (#221)")
	void plsql_out_helpers() {
		PlsqlOut<List<String>> list = new PlsqlOut<>();
		collections.listOut("null", list);
		assertThat(list.isPresent()).isFalse();
		assertThat(list.orElse(List.of())).isEmpty();
		assertThat(list.toOptional()).isEmpty();
		collections.listOut("empty", list);
		assertThat(list.isPresent()).isTrue();
		assertThat(list.toOptional()).contains(List.of());
		PlsqlOut<List<String>> inOut = PlsqlOut.of(List.of("x"));
		collections.listSet("null", inOut);
		assertThat(inOut.orElseGet(List::of)).isEmpty();
	}

	@Test
	@DisplayName("Optional in an OUT: refused as any Optional parameter, a PlsqlOut holding null for NULL")
	void optional_out_refused() {
		OptionalOut optionalOut = pkg(OptionalOut.class);
		assertThatThrownBy(() -> optionalOut.listOut("null", new PlsqlOut<>()))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("Optional is only supported as a return type");
	}

	@Test
	@DisplayName("validate passes")
	void validate() {
		assertThatCode(() -> PlsqlPackages.validate(collections)).doesNotThrowAnyException();
	}
}
