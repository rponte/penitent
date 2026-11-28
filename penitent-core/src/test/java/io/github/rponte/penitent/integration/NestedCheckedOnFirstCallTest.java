package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.PlsqlType;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * What a method maps is checked all the way down on its first call, whatever the values (#178): a nested type, or a
 * collection's element, that its Java class does not fit is refused then, as {@code validate} refuses it, not on the
 * day a value that is not {@code null} goes through it. Before, a nested type was bound the first time a value went
 * through it, so a class that did not fit worked by chance while the value was {@code null}.
 *
 * <p>{@code CHK_OUTER_T} holds a {@code CHK_INNER_T} of {@code A} and {@code B}, and a collection of them;
 * {@code BadInner} maps {@code A} only. The routines return, or take, an outer whose inner and collection are
 * {@code NULL}.
 */
class NestedCheckedOnFirstCallTest extends OracleIntegrationTest {

	/** CHK_INNER_T without B: does not fit. */
	record BadInner(BigDecimal a) {
	}

	record Outer(BigDecimal id, BadInner inner, List<BadInner> inners) {
	}

	/** CHK_INNER_T, and an outer that fits all the way down. */
	record Inner(BigDecimal a, BigDecimal b) {
	}

	record GoodOuter(BigDecimal id, Inner inner, List<Inner> inners) {
	}

	@PlsqlPackage("CHK_PKG")
	interface Pkg {
		@PlsqlRoutine("MAKE_OUTER")
		Outer makeOuter();

		@PlsqlRoutine("OUTER_ID")
		BigDecimal outerId(Outer pOuter);

		@PlsqlRoutine("MAKE_OUTERS")
		List<Outer> makeOuters();

		@PlsqlRoutine("MAKE_OUTER")
		GoodOuter makeGoodOuter();
	}

	interface Blocks {
		@PlsqlBlock(value = "begin :result := chk_pkg.make_outer; end;", resultType = "CHK_OUTER_T")
		Outer read();

		@PlsqlBlock("begin :result := chk_pkg.outer_id(:outer); end;")
		BigDecimal send(@PlsqlType("CHK_OUTER_T") Outer outer);
	}

	private static void ddl(String... statements) {
		try (Connection c = DATA_SOURCE.getConnection(); Statement s = c.createStatement()) {
			for (String sql : statements) {
				try {
					s.execute(sql);
				} catch (SQLException e) {
					if (!sql.startsWith("DROP")) {
						throw new IllegalStateException(sql, e);
					}
				}
			}
		} catch (SQLException e) {
			throw new IllegalStateException(e);
		}
	}

	@BeforeAll
	static void create() {
		drop();
		ddl("CREATE TYPE chk_inner_t AS OBJECT (a NUMBER, b NUMBER)",
				"CREATE TYPE chk_inner_list_t AS TABLE OF chk_inner_t",
				"CREATE TYPE chk_outer_t AS OBJECT (id NUMBER, inner chk_inner_t, inners chk_inner_list_t)",
				"CREATE TYPE chk_outer_list_t AS TABLE OF chk_outer_t",
				"CREATE PACKAGE chk_pkg AS FUNCTION make_outer RETURN chk_outer_t;"
						+ " FUNCTION outer_id(p_outer chk_outer_t) RETURN NUMBER;"
						+ " FUNCTION make_outers RETURN chk_outer_list_t; END;",
				"CREATE PACKAGE BODY chk_pkg AS"
						+ " FUNCTION make_outer RETURN chk_outer_t IS BEGIN RETURN chk_outer_t(1, NULL, NULL); END;"
						+ " FUNCTION outer_id(p_outer chk_outer_t) RETURN NUMBER IS BEGIN RETURN p_outer.id; END;"
						+ " FUNCTION make_outers RETURN chk_outer_list_t IS"
						+ " BEGIN RETURN chk_outer_list_t(chk_outer_t(1, NULL, NULL)); END; END;");
	}

	@AfterAll
	static void drop() {
		ddl("DROP PACKAGE chk_pkg", "DROP TYPE chk_outer_list_t FORCE", "DROP TYPE chk_outer_t FORCE",
				"DROP TYPE chk_inner_list_t FORCE", "DROP TYPE chk_inner_t FORCE");
	}

	private static Pkg pkg() {
		return PlsqlPackages.create(Pkg.class, DATA_SOURCE);
	}

	private static String validateMessage() {
		try {
			PlsqlPackages.validate(pkg());
			return null;
		} catch (PlsqlMappingException e) {
			return e.getMessage();
		}
	}

	@Test
	@DisplayName("a nested type that does not fit, read while null: refused on the first call, not by chance")
	void nested_read_while_null() {
		assertThatThrownBy(() -> pkg().makeOuter()).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("BadInner does not cover attribute(s) of").hasMessageContaining("[B NUMBER]");
	}

	@Test
	@DisplayName("a nested type that does not fit, sent while null: refused on the first call")
	void nested_sent_while_null() {
		assertThatThrownBy(() -> pkg().outerId(new Outer(BigDecimal.ONE, null, null)))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("BadInner does not cover attribute(s) of");
	}

	@Test
	@DisplayName("inside a collection's element, while null: refused on the first call")
	void nested_in_a_collection() {
		assertThatThrownBy(() -> pkg().makeOuters()).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("BadInner does not cover attribute(s) of");
	}

	@Test
	@DisplayName("the first call and validate refuse with the same message")
	void first_call_and_validate_agree() {
		String call = null;
		try {
			pkg().makeOuter();
		} catch (PlsqlMappingException e) {
			call = e.getMessage();
		}
		assertThat(call).isNotNull();
		assertThat(validateMessage()).contains(call.substring(call.indexOf("BadInner")));
	}

	@Test
	@DisplayName("a block's result type, nested, while null: refused on the first call")
	void block() {
		assertThatThrownBy(() -> PlsqlPackages.create(Blocks.class, DATA_SOURCE).read())
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("BadInner does not cover attribute(s) of");
	}

	@Test
	@DisplayName("a block's @PlsqlType parameter, nested, while null: refused on the first call")
	void block_parameter() {
		assertThatThrownBy(() -> PlsqlPackages.create(Blocks.class, DATA_SOURCE).send(new Outer(BigDecimal.ONE, null, null)))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("BadInner does not cover attribute(s) of");
	}

	@Test
	@DisplayName("a class that fits all the way down: read, its null inner and collection read as null")
	void fits() {
		assertThat(pkg().makeGoodOuter()).isEqualTo(new GoodOuter(BigDecimal.ONE, null, null));
	}
}
