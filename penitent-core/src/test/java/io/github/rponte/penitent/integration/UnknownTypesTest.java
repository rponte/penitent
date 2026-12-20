package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.Year;
import java.util.List;
import java.util.function.Function;

import org.assertj.core.api.SoftAssertions;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.zaxxer.hikari.HikariDataSource;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.convert.PlsqlConvert;
import io.github.rponte.penitent.convert.PlsqlConverter;
import io.github.rponte.penitent.convert.PlsqlConverters;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A Java type Penitent does not carry, declared for a scalar value without a converter (#206): refused by its type,
 * before the call and by {@code validate}, in every path, {@code null} included, rather than the driver's
 * {@code ORA-17004}, a refusal after the routine ran, or the type's {@code toString()} written without a word. A type
 * Penitent carries a subtype of, as {@code CharSequence}, {@code Number} or {@code Object}, is checked by the value.
 * And the converters around it: their {@code D}, what they return, the registry's messages, which one wins.
 */
class UnknownTypesTest extends OracleIntegrationTest {

	public interface Identifier {
		String value();
	}

	public record TaxId(String value) implements Identifier {
	}

	public static class Box {
		private String value;

		public Box() {
		}

		public Box(String value) {
			this.value = value;
		}

		public String getValue() {
			return value;
		}

		public void setValue(String value) {
			this.value = value;
		}
	}

	public record Row(TaxId s) {
	}

	@PlsqlPackage("UTX_PKG")
	interface Unknown {
		@PlsqlRoutine("F_IN")
		String inRecord(TaxId p);

		@PlsqlRoutine("F_IN")
		String inClass(Box p);

		@PlsqlRoutine("F_IN")
		String inYear(Year p);

		@PlsqlRoutine("F_IN")
		String inBuilder(StringBuilder p);

		@PlsqlRoutine("F_IN")
		String inInterface(Identifier p);

		@PlsqlRoutine("F_RET")
		TaxId ret();

		@PlsqlRoutine("P_OUT")
		void out(PlsqlOut<TaxId> p);

		@PlsqlRoutine("P_INOUT")
		void inOut(PlsqlOut<TaxId> p);

		@PlsqlRoutine("F_OBJ")
		Row attributeRead();

		@PlsqlRoutine("F_OBJ_IN")
		String attributeSent(Row p);

		@PlsqlRoutine("F_LIST")
		List<TaxId> elementRead();

		@PlsqlRoutine("F_LIST_IN")
		String elementSent(List<TaxId> p);
	}

	@PlsqlPackage("UTX_PKG")
	interface Cursors {
		@PlsqlRoutine("F_CUR")
		List<Row> column();

		@PlsqlRoutine("F_CUR_EMPTY")
		List<Row> emptyColumn();
	}

	/** Types Penitent carries a subtype of: checked by the value. */
	@PlsqlPackage("UTX_PKG")
	interface Supertypes {
		@PlsqlRoutine("F_IN")
		String inCharSequence(CharSequence p);

		@PlsqlRoutine("F_RET")
		CharSequence retCharSequence();

		@PlsqlRoutine("F_NUM")
		Number retNumber();
	}

	/** Object, which names no type: refused by the declaration (#441). */
	@PlsqlPackage("UTX_PKG")
	interface ObjectValues {
		@PlsqlRoutine("F_IN")
		String inObject(Object p);

		@PlsqlRoutine("F_RET")
		Object retObject();
	}

	@PlsqlPackage("UTX_PKG")
	interface Converted {
		@PlsqlRoutine("F_IN")
		String inRecord(TaxId p);

		@PlsqlRoutine("F_RET")
		TaxId ret();

		@PlsqlRoutine("F_IN")
		String inInterface(Identifier p);

		@PlsqlRoutine("F_DATE")
		LocalDate dateOnDate(LocalDate p);

		@PlsqlRoutine("F_IN")
		String dateOnText(LocalDate p);
	}

	public static class Annotated implements PlsqlConverter<TaxId, String> {
		@Override
		public String toDatabase(TaxId value) {
			return value == null ? null : "annotated " + value.value();
		}

		@Override
		public TaxId fromDatabase(String value) {
			return value == null ? null : new TaxId("annotated " + value);
		}
	}

	public static class ToBox implements PlsqlConverter<TaxId, Box> {
		@Override
		public Box toDatabase(TaxId value) {
			return value == null ? null : new Box(value.value());
		}

		@Override
		public TaxId fromDatabase(Box value) {
			return value == null ? null : new TaxId(value.getValue());
		}
	}

	@PlsqlPackage("UTX_PKG")
	interface AnnotatedOverRegistry {
		@PlsqlRoutine("F_IN")
		String inRecord(@PlsqlConvert(Annotated.class) TaxId p);
	}

	@PlsqlPackage("UTX_PKG")
	interface AnnotatedUnknownD {
		@PlsqlRoutine("F_IN")
		String inRecord(@PlsqlConvert(ToBox.class) TaxId p);
	}

	private static final PlsqlConverter<TaxId, String> TAX_ID = PlsqlConverter.ofNullable(TaxId.class, String.class,
			TaxId::value, TaxId::new);

	@BeforeAll
	static void create() {
		ddl("DROP PACKAGE utx_pkg", "DROP TYPE utx_t FORCE", "DROP TYPE utx_list FORCE",
				"CREATE TYPE utx_t AS OBJECT (s VARCHAR2(40))", "CREATE TYPE utx_list AS TABLE OF VARCHAR2(40)",
				"CREATE PACKAGE utx_pkg AS calls NUMBER := 0; FUNCTION f_in(p VARCHAR2) RETURN VARCHAR2;"
						+ " FUNCTION f_ret RETURN VARCHAR2; FUNCTION f_num RETURN NUMBER; PROCEDURE p_out(p OUT VARCHAR2);"
						+ " PROCEDURE p_inout(p IN OUT VARCHAR2); FUNCTION f_obj RETURN utx_t;"
						+ " FUNCTION f_obj_in(p utx_t) RETURN VARCHAR2; FUNCTION f_list RETURN utx_list;"
						+ " FUNCTION f_list_in(p utx_list) RETURN VARCHAR2; FUNCTION f_cur RETURN SYS_REFCURSOR;"
						+ " FUNCTION f_cur_empty RETURN SYS_REFCURSOR; FUNCTION f_date(p DATE) RETURN DATE; END;",
				"CREATE PACKAGE BODY utx_pkg AS"
						+ " FUNCTION f_in(p VARCHAR2) RETURN VARCHAR2 IS BEGIN calls := calls + 1; RETURN '[' || p || ']'; END;"
						+ " FUNCTION f_ret RETURN VARCHAR2 IS BEGIN calls := calls + 1; RETURN '2026'; END;"
						+ " FUNCTION f_num RETURN NUMBER IS BEGIN RETURN 1.5; END;"
						+ " PROCEDURE p_out(p OUT VARCHAR2) IS BEGIN calls := calls + 1; p := '2026'; END;"
						+ " PROCEDURE p_inout(p IN OUT VARCHAR2) IS BEGIN calls := calls + 1; p := p || '!'; END;"
						+ " FUNCTION f_obj RETURN utx_t IS BEGIN calls := calls + 1; RETURN utx_t('2026'); END;"
						+ " FUNCTION f_obj_in(p utx_t) RETURN VARCHAR2 IS BEGIN calls := calls + 1; RETURN p.s; END;"
						+ " FUNCTION f_list RETURN utx_list IS BEGIN calls := calls + 1; RETURN utx_list('2026'); END;"
						+ " FUNCTION f_list_in(p utx_list) RETURN VARCHAR2 IS BEGIN calls := calls + 1; RETURN p(1); END;"
						+ " FUNCTION f_cur RETURN SYS_REFCURSOR IS c SYS_REFCURSOR; BEGIN"
						+ " OPEN c FOR SELECT CAST('2026' AS VARCHAR2(40)) s FROM dual; RETURN c; END;"
						+ " FUNCTION f_cur_empty RETURN SYS_REFCURSOR IS c SYS_REFCURSOR; BEGIN"
						+ " OPEN c FOR SELECT CAST('2026' AS VARCHAR2(40)) s FROM dual WHERE 1 = 0; RETURN c; END;"
						+ " FUNCTION f_date(p DATE) RETURN DATE IS BEGIN RETURN p; END; END;");
	}

	@AfterAll
	static void drop() {
		ONE.close();
		ddl("DROP PACKAGE utx_pkg", "DROP TYPE utx_t FORCE", "DROP TYPE utx_list FORCE");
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

	/** One session, so that UTX_PKG.CALLS counts the calls of the proxies made on it. */
	private static final HikariDataSource ONE = onePool();

	private static HikariDataSource onePool() {
		HikariDataSource pool = newPool();
		pool.setMaximumPoolSize(1);
		return pool;
	}

	private static int calls() {
		try (Connection c = ONE.getConnection(); CallableStatement call = c.prepareCall("begin ? := utx_pkg.calls; end;")) {
			call.registerOutParameter(1, java.sql.Types.INTEGER);
			call.execute();
			return call.getInt(1);
		} catch (SQLException e) {
			throw new IllegalStateException(e);
		}
	}

	/** {@code call}, refused with a message that contains each of {@code parts}, before the routine runs. */
	private static void refusedBeforeTheCall(SoftAssertions softly, String what, ThrowingCallable call,
			String... parts) {
		int before = calls();
		softly.assertThatThrownBy(call).as(what).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContainingAll(parts);
		softly.assertThat(calls()).as(what + ": the routine did not run").isEqualTo(before);
	}

	// --- a type Penitent does not carry, refused by its type -----------------------------------------------------

	@Test
	@DisplayName("a type Penitent does not carry, sent or read in every path, is refused before the call, NULL included")
	void refused_by_its_type_in_every_path() {
		Unknown unknown = PlsqlPackages.create(Unknown.class, ONE);
		SoftAssertions softly = new SoftAssertions();
		String[] taxId = { "is a VARCHAR2, and TaxId is not a type Penitent carries",
				"declare a converter, as PlsqlConverter<TaxId, String>, with @PlsqlConvert or in a registry" };

		refusedBeforeTheCall(softly, "a record sent", () -> unknown.inRecord(new TaxId("x")), taxId);
		refusedBeforeTheCall(softly, "a record sent as null", () -> unknown.inRecord(null), taxId);
		refusedBeforeTheCall(softly, "a class sent", () -> unknown.inClass(new Box("x")),
				"is a VARCHAR2, and Box is not a type Penitent carries", "PlsqlConverter<Box, String>");
		refusedBeforeTheCall(softly, "a java.time type Penitent does not carry", () -> unknown.inYear(Year.of(2026)),
				"Year is not a type Penitent carries");
		refusedBeforeTheCall(softly, "a JDK type Penitent does not carry", () -> unknown.inBuilder(new StringBuilder()),
				"StringBuilder is not a type Penitent carries");
		refusedBeforeTheCall(softly, "an interface no carried type implements", () -> unknown.inInterface(new TaxId("x")),
				"Identifier is not a type Penitent carries");
		refusedBeforeTheCall(softly, "a return value", unknown::ret, taxId);
		refusedBeforeTheCall(softly, "an OUT", () -> unknown.out(new PlsqlOut<>()), taxId);
		refusedBeforeTheCall(softly, "an IN OUT", () -> unknown.inOut(PlsqlOut.of(new TaxId("x"))), taxId);
		refusedBeforeTheCall(softly, "an attribute read", unknown::attributeRead,
				"S of PENITENT_IT_CORE.UTX_T, which Row.s maps, is a VARCHAR2, and TaxId is not a type Penitent carries");
		refusedBeforeTheCall(softly, "an attribute sent, which was written as its toString()",
				() -> unknown.attributeSent(new Row(new TaxId("x"))), "TaxId is not a type Penitent carries");
		refusedBeforeTheCall(softly, "an element read", unknown::elementRead,
				"is a collection whose element is a VARCHAR2, and TaxId is not a type Penitent carries");
		refusedBeforeTheCall(softly, "an element sent, which was written as its toString()",
				() -> unknown.elementSent(List.of(new TaxId("x"))), "TaxId is not a type Penitent carries");
		softly.assertAll();
	}

	@Test
	@DisplayName("validate() refuses every method that declares a type Penitent does not carry")
	void validate_refuses_them() {
		Unknown unknown = PlsqlPackages.create(Unknown.class, DATA_SOURCE);

		assertThatThrownBy(() -> PlsqlPackages.validate(unknown)).isInstanceOf(PlsqlMappingException.class)
				.satisfies(e -> {
					SoftAssertions softly = new SoftAssertions();
					for (java.lang.reflect.Method method : Unknown.class.getDeclaredMethods()) {
						softly.assertThat(e.getMessage()).as(method.getName()).contains(method.getName() + "(");
					}
					softly.assertAll();
				});
	}

	@Test
	@DisplayName("a cursor's column of a type Penitent does not carry is refused as the cursor opens, empty or not")
	void a_cursor_column() {
		Cursors cursors = PlsqlPackages.create(Cursors.class, DATA_SOURCE);

		assertThatThrownBy(cursors::column).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("Row.s: cursor column S is a VARCHAR2, and TaxId is not a type Penitent carries");
		assertThatThrownBy(cursors::emptyColumn).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("TaxId is not a type Penitent carries");
	}

	// --- a type Penitent carries a subtype of: by the value ----------------------------------------------------------

	@Test
	@DisplayName("CharSequence and Number: what Penitent carries goes, any other value is refused on the call; Object is"
			+ " refused by the declaration (#441)")
	void supertypes_by_the_value() {
		Supertypes supertypes = PlsqlPackages.create(Supertypes.class, ONE);

		assertThat(supertypes.inCharSequence("x")).isEqualTo("[x]");
		assertThat(supertypes.retCharSequence()).isEqualTo("2026");
		assertThat(supertypes.retNumber()).isEqualTo(new java.math.BigDecimal("1.5"));
		PlsqlPackages.validate(supertypes);
		ObjectValues objects = PlsqlPackages.create(ObjectValues.class, ONE);
		SoftAssertions softly = new SoftAssertions();
		refusedBeforeTheCall(softly, "a StringBuilder as a CharSequence",
				() -> supertypes.inCharSequence(new StringBuilder("x")),
				"is a VARCHAR2, and the value is a StringBuilder, which is not a type Penitent carries");
		refusedBeforeTheCall(softly, "a String as an Object", () -> objects.inObject("x"), "VARCHAR2", "String",
				"not Object");
		refusedBeforeTheCall(softly, "a record as an Object", () -> objects.inObject(new TaxId("x")), "VARCHAR2",
				"String", "not Object");
		refusedBeforeTheCall(softly, "an Object returned", objects::retObject, "VARCHAR2", "String", "not Object");
		softly.assertAll();
	}

	// --- converters ------------------------------------------------------------------------------------------------

	@Test
	@DisplayName("a converter registered for a supertype or a subtype does not apply, and the message says so")
	void converters_apply_to_their_exact_type() {
		Converted forInterface = PlsqlPackages.create(Converted.class, DATA_SOURCE, PlsqlConverters.of(
				PlsqlConverter.ofNullable(Identifier.class, String.class, Identifier::value, TaxId::new)));
		Converted forRecord = PlsqlPackages.create(Converted.class, DATA_SOURCE, PlsqlConverters.of(TAX_ID));

		assertThatThrownBy(() -> forInterface.inRecord(new TaxId("x"))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContainingAll("TaxId is not a type Penitent carries",
						"a converter applies to its exact type: the registry's for Identifier does not apply to TaxId");
		assertThatThrownBy(() -> forRecord.inInterface(new TaxId("x"))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContainingAll("Identifier is not a type Penitent carries",
						"the registry's for TaxId does not apply to Identifier");
		assertThat(forRecord.inRecord(new TaxId("x"))).isEqualTo("[x]");
	}

	@Test
	@DisplayName("a converter's D must be a type Penitent carries: checked when registered, and when an annotation is used")
	void a_converters_database_type() {
		assertThatThrownBy(() -> PlsqlConverters.of(PlsqlConverter.ofNullable(TaxId.class, Box.class,
				t -> new Box(t.value()), b -> new TaxId(b.getValue())))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("the converter of TaxId converts it to a Box, which is not a type Penitent"
						+ " carries: D must be one, as String for a VARCHAR2");
		assertThatThrownBy(() -> PlsqlPackages.create(AnnotatedUnknownD.class, DATA_SOURCE).inRecord(new TaxId("x")))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("ToBox converts it to a Box, which is not a type Penitent carries");
	}

	@Test
	@DisplayName("what a converter returns is checked: a D on the way in, a J on the way out")
	@SuppressWarnings({ "unchecked", "rawtypes" })
	void what_a_converter_returns() {
		PlsqlConverter<TaxId, String> writesANumber = (PlsqlConverter) PlsqlConverter.ofNullable(TaxId.class,
				String.class, (Function) t -> 42, (Function) v -> new TaxId(String.valueOf(v)));
		PlsqlConverter<TaxId, String> readsAString = (PlsqlConverter) PlsqlConverter.ofNullable(TaxId.class,
				String.class, (Function) t -> ((TaxId) t).value(), (Function) v -> "not a TaxId");
		Converted writing = PlsqlPackages.create(Converted.class, ONE, PlsqlConverters.of(writesANumber));
		Converted reading = PlsqlPackages.create(Converted.class, ONE, PlsqlConverters.of(readsAString));

		SoftAssertions softly = new SoftAssertions();
		refusedBeforeTheCall(softly, "a converter that writes an Integer for a String",
				() -> writing.inRecord(new TaxId("x")),
				"the converter of TaxId returned 42, an Integer, where its D is String");
		softly.assertThatThrownBy(reading::ret).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("the converter of TaxId returned 'not a TaxId', a String, where its J is TaxId");
		softly.assertAll();
	}

	@Test
	@DisplayName("the registry: two converters for one type refused, saying how to override; a null one refused")
	void the_registrys_messages() {
		assertThatThrownBy(() -> PlsqlConverters.of(TAX_ID, PlsqlConverter.ofNullable(TaxId.class, Long.class,
				t -> 1L, l -> new TaxId(String.valueOf(l))))).isInstanceOf(PlsqlMappingException.class)
				.hasMessage("PlsqlConverters.of has two converters for TaxId, the converter of TaxId to String and the"
						+ " converter of TaxId to Long: keep one, or add the other with PlsqlConverters.with, which"
						+ " replaces the converter of the same type");
		assertThatThrownBy(() -> PlsqlConverters.of(TAX_ID, null)).isInstanceOf(NullPointerException.class)
				.hasMessage("the converter at position 2 of PlsqlConverters.of is null");
	}

	@Test
	@DisplayName("which one wins: @PlsqlConvert over the registry, with() over what it adds to")
	void which_one_wins() {
		PlsqlConverters registry = PlsqlConverters.of(TAX_ID);
		PlsqlConverters overridden = registry.with(PlsqlConverters.of(PlsqlConverter.ofNullable(TaxId.class,
				String.class, t -> "with " + t.value(), TaxId::new)));

		assertThat(PlsqlPackages.create(AnnotatedOverRegistry.class, DATA_SOURCE, registry).inRecord(new TaxId("x")))
				.isEqualTo("[annotated x]");
		assertThat(PlsqlPackages.create(Converted.class, DATA_SOURCE, overridden).inRecord(new TaxId("x")))
				.isEqualTo("[with x]");
	}

	@Test
	@DisplayName("a converter for a type Penitent carries replaces its built-in conversion everywhere")
	void a_converter_for_a_carried_type() {
		Converted dates = PlsqlPackages.create(Converted.class, DATA_SOURCE, PlsqlConverters.of(
				PlsqlConverter.ofNullable(LocalDate.class, String.class, LocalDate::toString, LocalDate::parse)));

		assertThat(dates.dateOnText(LocalDate.of(2026, 11, 28))).isEqualTo("[2026-11-28]");
		assertThatThrownBy(() -> dates.dateOnDate(LocalDate.of(2026, 11, 28))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("is a DATE, and a String would be read in the session's date format");
	}
}
