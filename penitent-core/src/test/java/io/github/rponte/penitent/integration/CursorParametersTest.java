package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.util.List;
import java.util.function.Consumer;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlBind;
import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlSchema;
import io.github.rponte.penitent.PlsqlType;
import io.github.rponte.penitent.exception.PlsqlExecutionException;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A cursor as a routine's {@code IN} or {@code IN OUT} parameter (#358). Penitent reads a cursor whole during the call
 * and never sends one, so such a routine is refused, by {@code validate} and before the first call alike, whatever the
 * Java type, the cursor weak or strong, the routine a package's or standalone, a function or a procedure, bound by
 * position or by name. Before, it passed {@code validate} and failed at the call with the driver's raw error
 * ({@code ORA-17004}, {@code ORA-17012}, {@code ORA-17018}). The ways out the refusal points to work with nothing new:
 * a cursor opened in a block, over a query or over a collection sent from Java. #364 keeps sending one by value.
 */
class CursorParametersTest extends OracleIntegrationTest {

	private static final String WAY_OUT = ", which Penitent reads but never sends: open it in a @PlsqlBlock and hand it"
			+ " to the routine, as in declare c sys_refcursor; begin open c for select ...; :result := pkg.routine(c);"
			+ " end;, or send the rows as a TABLE OF collection and open the cursor over table(:rows) in the block";

	record Row(Long id, String description) {
	}

	record Item(Long id, String description, BigDecimal quantity, LocalDate registeredAt) {
	}

	@PlsqlPackage("FIXTURE_CURSOR_IN")
	interface PackageFunction {
		BigDecimal sumIds(List<Row> pRows);
	}

	@PlsqlPackage(value = "FIXTURE_CURSOR_IN", bind = PlsqlBind.BY_NAME)
	interface PackageByName {
		BigDecimal sumIds(List<Row> pRows);
	}

	@PlsqlPackage("FIXTURE_CURSOR_IN")
	interface StrongCursor {
		BigDecimal sumStrong(List<Item> pRows);
	}

	@PlsqlPackage("FIXTURE_CURSOR_IN")
	interface ProcedureWithOut {
		void sumOut(List<Row> pRows, PlsqlOut<BigDecimal> pTotal);
	}

	@PlsqlPackage("FIXTURE_CURSOR_IN")
	interface InOut {
		void echo(PlsqlOut<List<Row>> pRows);
	}

	@PlsqlPackage("FIXTURE_CURSOR_IN")
	interface AsResultSet {
		BigDecimal sumIds(ResultSet pRows);
	}

	@PlsqlSchema
	interface StandaloneFunction {
		BigDecimal fixtureCursorSum(List<Row> pRows);
	}

	@PlsqlSchema
	interface StandaloneInOut {
		void fixtureCursorEcho(PlsqlOut<List<Row>> pRows);
	}

	interface BlockSendsCursor {
		@PlsqlBlock("begin :result := fixture_cursor_in.sum_ids(:rows); end;")
		BigDecimal sum(@PlsqlType("SYS_REFCURSOR") List<Row> rows);
	}

	/** Refused by {@code validate} and by the first call with the same message, the type's name ahead in validate's. */
	private static <T> String refusedAlike(Class<T> type, Consumer<T> firstCall) {
		PlsqlMappingException validated = catchThrowableOfType(PlsqlMappingException.class,
				() -> PlsqlPackages.validate(PlsqlPackages.create(type, DATA_SOURCE)));
		PlsqlMappingException called = catchThrowableOfType(PlsqlMappingException.class,
				() -> firstCall.accept(PlsqlPackages.create(type, DATA_SOURCE)));
		assertThat(validated).as("validate").isNotNull();
		assertThat(called).as("the first call").isNotNull();
		assertThat(validated.getMessage()).isEqualTo(type.getName() + "." + called.getMessage());
		return called.getMessage();
	}

	private static final List<Row> ROWS = List.of(new Row(1L, "one"), new Row(2L, "two"));

	@Nested
	@DisplayName("Refused")
	class Refused {

		@Test
		@DisplayName("a package's function, by position")
		void package_function() {
			assertThat(refusedAlike(PackageFunction.class, r -> r.sumIds(ROWS)))
					.contains("P_ROWS of ").contains(".FIXTURE_CURSOR_IN.SUM_IDS is an IN cursor" + WAY_OUT);
		}

		@Test
		@DisplayName("a package's function, by name")
		void by_name() {
			assertThat(refusedAlike(PackageByName.class, r -> r.sumIds(ROWS)))
					.contains("SUM_IDS is an IN cursor" + WAY_OUT);
		}

		@Test
		@DisplayName("null, which the routine got as no cursor at all, ORA-01001")
		void null_value() {
			PackageFunction proxy = PlsqlPackages.create(PackageFunction.class, DATA_SOURCE);
			assertThatThrownBy(() -> proxy.sumIds(null)).isInstanceOf(PlsqlMappingException.class)
					.hasMessageContaining("is an IN cursor" + WAY_OUT);
		}

		@Test
		@DisplayName("a strong cursor, REF CURSOR RETURN a %ROWTYPE")
		void strong() {
			assertThat(refusedAlike(StrongCursor.class, r -> r.sumStrong(List.of())))
					.contains("SUM_STRONG is an IN cursor" + WAY_OUT);
		}

		@Test
		@DisplayName("a procedure with an OUT besides")
		void procedure() {
			assertThat(refusedAlike(ProcedureWithOut.class, r -> r.sumOut(ROWS, new PlsqlOut<>())))
					.contains("SUM_OUT is an IN cursor" + WAY_OUT);
		}

		@Test
		@DisplayName("an IN OUT cursor, empty or not")
		void in_out() {
			assertThat(refusedAlike(InOut.class, r -> r.echo(new PlsqlOut<>())))
					.contains("ECHO is an IN OUT cursor" + WAY_OUT);
			InOut proxy = PlsqlPackages.create(InOut.class, DATA_SOURCE);
			assertThatThrownBy(() -> proxy.echo(PlsqlOut.of(ROWS))).isInstanceOf(PlsqlMappingException.class)
					.hasMessageContaining("is an IN OUT cursor");
		}

		@Test
		@DisplayName("a JDBC ResultSet, which the driver would send only open, from the same connection")
		void result_set() {
			assertThat(refusedAlike(AsResultSet.class, r -> r.sumIds(null)))
					.contains("SUM_IDS is an IN cursor" + WAY_OUT);
		}

		@Test
		@DisplayName("a standalone function, IN, and a standalone procedure, IN OUT")
		void standalone() {
			assertThat(refusedAlike(StandaloneFunction.class, r -> r.fixtureCursorSum(ROWS)))
					.contains("FIXTURE_CURSOR_SUM is an IN cursor" + WAY_OUT);
			assertThat(refusedAlike(StandaloneInOut.class, r -> r.fixtureCursorEcho(new PlsqlOut<>())))
					.contains("FIXTURE_CURSOR_ECHO is an IN OUT cursor" + WAY_OUT);
		}

		@Test
		@DisplayName("a block's parameter named SYS_REFCURSOR: refused as a cursor, no longer as a composite")
		void block_parameter() {
			assertThat(refusedAlike(BlockSendsCursor.class, b -> b.sum(ROWS)))
					.isEqualTo("sum(List): parameter rows is a cursor, which Penitent reads but never sends: open it in"
							+ " the block, as in declare c sys_refcursor; begin open c for select ...; end;, or send the"
							+ " rows as a TABLE OF collection and open the cursor over table(:rows)");
		}
	}

	interface WaysOut {
		@PlsqlBlock("declare c sys_refcursor; begin open c for select level id, 'n' || level description from dual"
				+ " connect by level <= :n; :result := fixture_cursor_in.sum_ids(c); end;")
		BigDecimal openFor(int n);

		@PlsqlBlock("begin select fixture_cursor_in.sum_ids(cursor(select level id, 'n' || level description from dual"
				+ " connect by level <= :n)) into :result from dual; end;")
		BigDecimal cursorExpression(int n);

		@PlsqlBlock("begin :result := fixture_cursor_in.sum_ids(cursor(select 1 id, 'x' description from dual)); end;")
		BigDecimal cursorExpressionOutsideSql();

		@PlsqlBlock("declare c sys_refcursor; begin open c for select 5 id, 'x' description from dual;"
				+ " fixture_cursor_in.sum_out(c, :total); end;")
		void procedure(PlsqlOut<BigDecimal> total);

		@PlsqlBlock("declare c fixture_cursor_in.t_cur; begin open c for select 7 id, 'x' description, 1 quantity,"
				+ " date '2026-12-06' registered_at from dual; :result := fixture_cursor_in.sum_strong(c); end;")
		BigDecimal strong();

		@PlsqlBlock("declare c sys_refcursor; begin open c for select 2 id, 'a' description from dual union all"
				+ " select 3, 'b' from dual; fixture_cursor_in.echo(c); :rows := c; end;")
		void inOut(@PlsqlType("SYS_REFCURSOR") PlsqlOut<List<Row>> rows);

		@PlsqlBlock("declare c sys_refcursor; begin open c for select id, description from table(:rows);"
				+ " :result := fixture_cursor_in.sum_ids(c); end;")
		BigDecimal objects(@PlsqlType("CURSOR_ROW_LIST_T") List<Row> rows);

		@PlsqlBlock("declare l fixture_cursor_in.row_list := :rows; c sys_refcursor; begin open c for select id,"
				+ " description from table(l); :result := fixture_cursor_in.sum_ids(c); end;")
		BigDecimal records(@PlsqlType("FIXTURE_CURSOR_IN.ROW_LIST") List<Row> rows);

		@PlsqlBlock("declare l fixture_cursor_in.item_list := :rows; c fixture_cursor_in.t_cur; begin open c for"
				+ " select * from table(l); :result := fixture_cursor_in.sum_strong(c); end;")
		BigDecimal rowtypes(@PlsqlType("FIXTURE_CURSOR_IN.ITEM_LIST") List<Item> rows);
	}

	@Nested
	@DisplayName("The ways out, with nothing new")
	class WaysOutWork {

		private final WaysOut blocks = PlsqlPackages.create(WaysOut.class, DATA_SOURCE);

		@Test
		@DisplayName("a cursor opened in the block over a query, or a CURSOR expression inside a SELECT")
		void opened_in_the_block() {
			assertThat(blocks.openFor(3)).isEqualByComparingTo("6");
			assertThat(blocks.cursorExpression(3)).isEqualByComparingTo("6");
		}

		@Test
		@DisplayName("a CURSOR expression outside SQL does not compile: PLS-00405")
		void cursor_expression_outside_sql() {
			assertThatThrownBy(blocks::cursorExpressionOutsideSql).isInstanceOf(PlsqlExecutionException.class)
					.hasMessageContaining("PLS-00405");
		}

		@Test
		@DisplayName("a procedure, a strong cursor, and an IN OUT read back")
		void procedure_strong_in_out() {
			PlsqlOut<BigDecimal> total = new PlsqlOut<>();
			blocks.procedure(total);
			assertThat(total.get()).isEqualByComparingTo("5");

			assertThat(blocks.strong()).isEqualByComparingTo("7");

			PlsqlOut<List<Row>> rows = new PlsqlOut<>();
			blocks.inOut(rows);
			assertThat(rows.get()).containsExactly(new Row(5L, "total"));
		}

		@Test
		@DisplayName("rows sent from Java as a collection of OBJECTs, RECORDs or %ROWTYPEs, empty and null included")
		void collections() {
			assertThat(blocks.objects(ROWS)).isEqualByComparingTo("3");
			assertThat(blocks.objects(List.of())).isEqualByComparingTo("0");
			assertThat(blocks.objects(null)).isEqualByComparingTo("0");
			List<Item> items = List.of(new Item(4L, "x", BigDecimal.ONE, LocalDate.of(2026, 12, 6)));
			if (DATABASE_MAJOR_VERSION < 12) {
				// Oracle 11.2 describes a package's types only through its routines' arguments, and no routine of
				// FIXTURE_CURSOR_IN takes ROW_LIST or ITEM_LIST, which only blocks use (#722)
				assertThatThrownBy(() -> blocks.records(ROWS)).isInstanceOf(PlsqlMappingException.class)
						.hasMessageContaining("type FIXTURE_CURSOR_IN.ROW_LIST is not described on Oracle 11.2, whose"
								+ " dictionary describes a package's types only through the arguments of its routines, and"
								+ " no routine of FIXTURE_CURSOR_IN takes or returns it")
						.hasMessageContaining("declare it as a type of the schema, with CREATE TYPE");
				assertThatThrownBy(() -> blocks.rowtypes(items)).isInstanceOf(PlsqlMappingException.class)
						.hasMessageContaining("type FIXTURE_CURSOR_IN.ITEM_LIST is not described on Oracle 11.2");
				return;
			}
			assertThat(blocks.records(ROWS)).isEqualByComparingTo("3");
			assertThat(blocks.rowtypes(items)).isEqualByComparingTo("4");
		}
	}
}
