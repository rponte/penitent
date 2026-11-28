package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlAttr;
import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlTransient;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A Java property that no attribute of its composite type has, as after the attribute was dropped or renamed in the
 * database while the application still maps it. Reading, it would come back {@code null} as if the database had
 * sent one; writing, the value the application set in it would be dropped. Neither says a word, so it is refused,
 * as an attribute no property covers is: for an OBJECT, a package RECORD and a {@code %ROWTYPE}, reading and writing.
 */
class PropertyWithoutAttributeTest extends OracleIntegrationTest {

	/** {@code c} matches no attribute: the types have {@code a} and {@code b} only. */
	record Wider(BigDecimal a, BigDecimal b, BigDecimal c) {
	}

	/** {@code c} and {@code count} are the application's own. */
	record Marked(BigDecimal a, BigDecimal b, @PlsqlTransient BigDecimal c, @PlsqlTransient int count) {
	}

	/** A bean with a field of its own, and a derived getter. */
	public static class MarkedBean {
		private BigDecimal a;
		private BigDecimal b;
		@PlsqlTransient
		private boolean highlighted = true;

		public BigDecimal getA() {
			return a;
		}

		public void setA(BigDecimal a) {
			this.a = a;
		}

		public BigDecimal getB() {
			return b;
		}

		public void setB(BigDecimal b) {
			this.b = b;
		}

		public boolean isHighlighted() {
			return highlighted;
		}

		@PlsqlTransient
		public String getLabel() {
			return a + "/" + b;
		}
	}

	/** {@code @PlsqlTransient} and {@code @PlsqlAttr} on one property: a contradiction. */
	record Contradiction(BigDecimal a, @PlsqlTransient @PlsqlAttr("B") BigDecimal b) {
	}

	/** {@code b} is transient, so the attribute {@code B} is covered by nothing. */
	record TransientMatching(BigDecimal a, @PlsqlTransient BigDecimal b) {
	}

	interface Cursors {
		@PlsqlBlock("begin open :result for select 1 a, 2 b from dual; end;")
		java.util.List<Wider> wider();

		@PlsqlBlock("begin open :result for select 1 a, 2 b from dual; end;")
		java.util.List<Marked> marked();
	}

	@PlsqlPackage("PWA_PKG")
	interface MarkedPkg {
		@io.github.rponte.penitent.PlsqlRoutine("MAKE_OBJ")
		Marked makeObj();

		@io.github.rponte.penitent.PlsqlRoutine("SUM_OBJ")
		BigDecimal sumObj(Marked pValue);

		@io.github.rponte.penitent.PlsqlRoutine("MAKE_ROW")
		MarkedBean makeRow();

		@io.github.rponte.penitent.PlsqlRoutine("SUM_ROW")
		BigDecimal sumRow(MarkedBean pValue);

		@io.github.rponte.penitent.PlsqlRoutine("MAKE_REC")
		Contradiction contradiction();

		@io.github.rponte.penitent.PlsqlRoutine("MAKE_REC")
		TransientMatching transientMatching();
	}

	@PlsqlPackage("PWA_PKG")
	interface Pkg {
		Wider makeObj();

		BigDecimal sumObj(Wider pValue);

		Wider makeRec();

		BigDecimal sumRec(Wider pValue);

		Wider makeRow();

		BigDecimal sumRow(Wider pValue);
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
		ddl("CREATE TYPE pwa_t AS OBJECT (a NUMBER, b NUMBER)", "CREATE TABLE pwa_tab (a NUMBER, b NUMBER)",
				"CREATE PACKAGE pwa_pkg AS TYPE rec IS RECORD (a NUMBER, b NUMBER);"
						+ " FUNCTION make_obj RETURN pwa_t; FUNCTION sum_obj(p_value pwa_t) RETURN NUMBER;"
						+ " FUNCTION make_rec RETURN rec; FUNCTION sum_rec(p_value rec) RETURN NUMBER;"
						+ " FUNCTION make_row RETURN pwa_tab%ROWTYPE;"
						+ " FUNCTION sum_row(p_value pwa_tab%ROWTYPE) RETURN NUMBER; END;",
				"CREATE PACKAGE BODY pwa_pkg AS"
						+ " FUNCTION make_obj RETURN pwa_t IS BEGIN RETURN pwa_t(1, 2); END;"
						+ " FUNCTION sum_obj(p_value pwa_t) RETURN NUMBER IS BEGIN RETURN p_value.a + p_value.b; END;"
						+ " FUNCTION make_rec RETURN rec IS r rec; BEGIN r.a := 1; r.b := 2; RETURN r; END;"
						+ " FUNCTION sum_rec(p_value rec) RETURN NUMBER IS BEGIN RETURN p_value.a + p_value.b; END;"
						+ " FUNCTION make_row RETURN pwa_tab%ROWTYPE IS r pwa_tab%ROWTYPE;"
						+ " BEGIN r.a := 1; r.b := 2; RETURN r; END;"
						+ " FUNCTION sum_row(p_value pwa_tab%ROWTYPE) RETURN NUMBER IS"
						+ " BEGIN RETURN p_value.a + p_value.b; END; END;");
	}

	@AfterAll
	static void drop() {
		ddl("DROP PACKAGE pwa_pkg", "DROP TABLE pwa_tab", "DROP TYPE pwa_t FORCE");
	}

	private static final Wider VALUE = new Wider(BigDecimal.ONE, BigDecimal.valueOf(2), BigDecimal.TEN);

	private static Pkg pkg() {
		return PlsqlPackages.create(Pkg.class, DATA_SOURCE);
	}

	@Test
	@DisplayName("an OBJECT read: refused, not c null as if the database had sent it")
	void object_read() {
		assertThatThrownBy(() -> pkg().makeObj()).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("Wider.c").hasMessageContaining("PWA_T");
	}

	@Test
	@DisplayName("an OBJECT written: refused, not c's value dropped")
	void object_written() {
		assertThatThrownBy(() -> pkg().sumObj(VALUE)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("Wider.c").hasMessageContaining("PWA_T");
	}

	@Test
	@DisplayName("a package RECORD read: refused")
	void record_read() {
		assertThatThrownBy(() -> pkg().makeRec()).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("Wider.c").hasMessageContaining("REC");
	}

	@Test
	@DisplayName("a package RECORD written: refused")
	void record_written() {
		assertThatThrownBy(() -> pkg().sumRec(VALUE)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("Wider.c").hasMessageContaining("REC");
	}

	@Test
	@DisplayName("a %ROWTYPE read: refused")
	void rowtype_read() {
		assertThatThrownBy(() -> pkg().makeRow()).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("Wider.c").hasMessageContaining("PWA_TAB");
	}

	@Test
	@DisplayName("a %ROWTYPE written: refused")
	void rowtype_written() {
		assertThatThrownBy(() -> pkg().sumRow(VALUE)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("Wider.c").hasMessageContaining("PWA_TAB");
	}

	@Test
	@DisplayName("validate: refuses it too")
	void validate() {
		assertThatThrownBy(() -> PlsqlPackages.validate(pkg())).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("Wider.c");
	}
	private static MarkedPkg marked() {
		return PlsqlPackages.create(MarkedPkg.class, DATA_SOURCE);
	}

	@Test
	@DisplayName("@PlsqlTransient on a record's components: read with null and a primitive's default, and not sent")
	void transient_record() {
		assertThat(marked().makeObj()).isEqualTo(new Marked(BigDecimal.ONE, BigDecimal.valueOf(2), null, 0));
		assertThat(marked().sumObj(new Marked(BigDecimal.ONE, BigDecimal.valueOf(2), BigDecimal.TEN, 5)))
				.isEqualByComparingTo("3");
	}

	@Test
	@DisplayName("@PlsqlTransient on a bean's field and on a derived getter: the field keeps its value, both ways")
	void transient_bean() {
		MarkedBean read = marked().makeRow();
		assertThat(read.getA()).isEqualByComparingTo("1");
		assertThat(read.isHighlighted()).isTrue();
		assertThat(read.getLabel()).isEqualTo("1/2");
		assertThat(marked().sumRow(read)).isEqualByComparingTo("3");
	}

	@Test
	@DisplayName("@PlsqlTransient with @PlsqlAttr on one property: refused, a contradiction")
	void transient_with_attr() {
		assertThatThrownBy(() -> marked().contradiction()).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("Contradiction.b").hasMessageContaining("@PlsqlTransient")
				.hasMessageContaining("@PlsqlAttr");
	}

	@Test
	@DisplayName("@PlsqlTransient on a property named as an attribute: the attribute is still to cover")
	void transient_matching_an_attribute() {
		assertThatThrownBy(() -> marked().transientMatching()).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("does not cover attribute(s)").hasMessageContaining("[B NUMBER]");
	}

	@Test
	@DisplayName("a cursor's row with a property no column has: refused, not c null")
	void cursor_property_without_column() {
		assertThatThrownBy(() -> PlsqlPackages.create(Cursors.class, DATA_SOURCE).wider())
				.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("Wider.c");
	}

	@Test
	@DisplayName("a cursor's row with @PlsqlTransient properties: read, they left to their defaults")
	void cursor_transient() {
		assertThat(PlsqlPackages.create(Cursors.class, DATA_SOURCE).marked())
				.containsExactly(new Marked(BigDecimal.ONE, BigDecimal.valueOf(2), null, 0));
	}
}
