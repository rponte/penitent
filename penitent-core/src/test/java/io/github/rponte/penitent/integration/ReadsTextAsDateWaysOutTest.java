package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.zaxxer.hikari.HikariDataSource;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.convert.PlsqlConvert;
import io.github.rponte.penitent.convert.PlsqlConverter;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.exception.PlsqlRoutineRaisedException;

/**
 * The other side of {@link ReadsTextAsDateTest} (#199): the ways out of the refusal, in every path; a converter that
 * reads the text as a date itself refused as well; what the rule does not touch, a date read as a date and a text as a
 * {@code String}, a {@code UUID} or an enum; and a block, whose {@code :result} has no type in the dictionary, read by
 * the session.
 */
class ReadsTextAsDateWaysOutTest extends OracleIntegrationTest {

	/** The routine's format, as only the application knows it. */
	private static final DateTimeFormatter BRAZILIAN = DateTimeFormatter.ofPattern("dd/MM/uuuu", Locale.ROOT);

	/** The way out: the routine's format, in Java, the same on every machine. */
	public static class BrazilianDate implements PlsqlConverter<LocalDate, String> {

		@Override
		public String toDatabase(LocalDate value) {
			return value == null ? null : value.format(BRAZILIAN);
		}

		@Override
		public LocalDate fromDatabase(String value) {
			return value == null ? null : LocalDate.parse(value, BRAZILIAN);
		}
	}

	/** Not a way out: its database type is a date, read from the text by the driver as before. */
	public static class Untouched implements PlsqlConverter<LocalDate, LocalDate> {

		@Override
		public LocalDate toDatabase(LocalDate value) {
			return value;
		}

		@Override
		public LocalDate fromDatabase(LocalDate value) {
			return value;
		}
	}

	enum Status {
		OPEN
	}

	record Row(@PlsqlConvert(BrazilianDate.class) LocalDate s) {
	}

	record Text(String s) {
	}

	@PlsqlPackage("RTW_PKG")
	interface WaysOut {
		// a String, parsed in Java
		String txt();

		@PlsqlConvert(BrazilianDate.class)
		@PlsqlRoutine("TXT")
		LocalDate converted();

		@PlsqlRoutine("OUT_TXT")
		void convertedOut(@PlsqlConvert(BrazilianDate.class) PlsqlOut<LocalDate> pValue);

		@PlsqlRoutine("OBJ")
		Row convertedAttribute();

		@PlsqlConvert(BrazilianDate.class)
		@PlsqlRoutine("LIST")
		List<LocalDate> convertedElements();

		@PlsqlRoutine("CUR")
		List<Row> convertedColumn();

		@PlsqlConvert(BrazilianDate.class)
		@PlsqlRoutine("CUR")
		List<LocalDate> convertedScalarColumn();

		@PlsqlRoutine("OBJ")
		Text attributeAsText();
	}

	@PlsqlPackage("RTW_PKG")
	interface WrongConverter {
		@PlsqlConvert(Untouched.class)
		@PlsqlRoutine("TXT")
		LocalDate untouched();
	}

	@PlsqlPackage("RTW_PKG")
	interface Untouched2 {
		@PlsqlRoutine("DTE")
		LocalDate dateAsLocalDate();

		@PlsqlRoutine("DTE")
		LocalDateTime dateAsLocalDateTime();

		@PlsqlRoutine("DTE")
		java.util.Date dateAsUtilDate();

		@PlsqlRoutine("DTE")
		java.sql.Timestamp dateAsTimestamp();

		@PlsqlRoutine("UID")
		UUID textAsUuid();

		@PlsqlRoutine("STATUS")
		Status textAsEnum();

		@PlsqlRoutine("TXT")
		String textAsString();
	}

	interface Blocks {
		@PlsqlBlock("begin :result := rtw_pkg.txt; end;")
		LocalDate brazilianText();

		@PlsqlBlock("begin :result := rtw_pkg.us_txt; end;")
		LocalDate americanText();
	}

	@BeforeAll
	static void create() {
		ddl("DROP PACKAGE rtw_pkg", "DROP TYPE rtw_t FORCE", "DROP TYPE rtw_list FORCE",
				"CREATE TYPE rtw_t AS OBJECT (s VARCHAR2(20))", "CREATE TYPE rtw_list AS TABLE OF VARCHAR2(20)",
				"CREATE PACKAGE rtw_pkg AS FUNCTION txt RETURN VARCHAR2; FUNCTION us_txt RETURN VARCHAR2;"
						+ " PROCEDURE out_txt(p_value OUT VARCHAR2); FUNCTION obj RETURN rtw_t; FUNCTION list RETURN rtw_list;"
						+ " FUNCTION cur RETURN SYS_REFCURSOR; FUNCTION dte RETURN DATE; FUNCTION uid RETURN VARCHAR2;"
						+ " FUNCTION status RETURN VARCHAR2; END;",
				"CREATE PACKAGE BODY rtw_pkg AS FUNCTION txt RETURN VARCHAR2 IS BEGIN RETURN '28/11/2026'; END;"
						+ " FUNCTION us_txt RETURN VARCHAR2 IS BEGIN RETURN '28-NOV-26'; END;"
						+ " PROCEDURE out_txt(p_value OUT VARCHAR2) IS BEGIN p_value := txt; END;"
						+ " FUNCTION obj RETURN rtw_t IS BEGIN RETURN rtw_t(txt); END;"
						+ " FUNCTION list RETURN rtw_list IS BEGIN RETURN rtw_list(txt); END;"
						+ " FUNCTION cur RETURN SYS_REFCURSOR IS c SYS_REFCURSOR; BEGIN"
						+ " OPEN c FOR SELECT rtw_pkg.txt s FROM dual; RETURN c; END;"
						+ " FUNCTION dte RETURN DATE IS BEGIN RETURN TO_DATE('2026-11-28 13:45:07', 'YYYY-MM-DD HH24:MI:SS'); END;"
						+ " FUNCTION uid RETURN VARCHAR2 IS BEGIN RETURN '123e4567-e89b-12d3-a456-426614174000'; END;"
						+ " FUNCTION status RETURN VARCHAR2 IS BEGIN RETURN 'OPEN'; END; END;");
	}

	@AfterAll
	static void drop() {
		ddl("DROP PACKAGE rtw_pkg", "DROP TYPE rtw_t FORCE", "DROP TYPE rtw_list FORCE");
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

	private static final LocalDate NOVEMBER_28 = LocalDate.of(2026, 11, 28);

	@Test
	@DisplayName("a String, parsed in Java with the routine's format")
	void a_string_parsed_in_java() {
		String text = PlsqlPackages.create(WaysOut.class, DATA_SOURCE).txt();

		assertThat(LocalDate.parse(text, BRAZILIAN)).isEqualTo(NOVEMBER_28);
	}

	@Test
	@DisplayName("a converter to and from the text, with the routine's format: a return, an OUT, an attribute, an element, a column")
	void a_converter_in_every_path() {
		WaysOut ways = PlsqlPackages.create(WaysOut.class, DATA_SOURCE);

		assertThat(ways.converted()).isEqualTo(NOVEMBER_28);
		PlsqlOut<LocalDate> out = new PlsqlOut<>();
		ways.convertedOut(out);
		assertThat(out.get()).isEqualTo(NOVEMBER_28);
		assertThat(ways.convertedAttribute()).isEqualTo(new Row(NOVEMBER_28));
		assertThat(ways.convertedElements()).containsExactly(NOVEMBER_28);
		assertThat(ways.convertedColumn()).containsExactly(new Row(NOVEMBER_28));
		assertThat(ways.convertedScalarColumn()).containsExactly(NOVEMBER_28);
		assertThat(ways.attributeAsText()).isEqualTo(new Text("28/11/2026"));
	}

	@Test
	@DisplayName("a converter whose database type is a date reads the text as one: refused as well")
	void a_converter_that_reads_a_date() {
		WrongConverter wrong = PlsqlPackages.create(WrongConverter.class, DATA_SOURCE);

		assertThatThrownBy(wrong::untouched).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("the return value of PENITENT_IT_CORE.RTW_PKG.TXT is a VARCHAR2, and a LocalDate would be"
						+ " read from its text");
	}

	@Test
	@DisplayName("what the rule does not touch: a date read as a date, a text as a String, a UUID or an enum")
	void what_it_does_not_touch() {
		Untouched2 untouched = PlsqlPackages.create(Untouched2.class, DATA_SOURCE);

		assertThat(untouched.dateAsLocalDate()).isEqualTo(NOVEMBER_28);
		assertThat(untouched.dateAsLocalDateTime()).isEqualTo(LocalDateTime.of(2026, 11, 28, 13, 45, 7));
		assertThat(untouched.dateAsUtilDate()).isNotNull();
		assertThat(untouched.dateAsTimestamp().toLocalDateTime()).isEqualTo(LocalDateTime.of(2026, 11, 28, 13, 45, 7));
		assertThat(untouched.textAsUuid()).isEqualTo(UUID.fromString("123e4567-e89b-12d3-a456-426614174000"));
		assertThat(untouched.textAsEnum()).isEqualTo(Status.OPEN);
		assertThat(untouched.textAsString()).isEqualTo("28/11/2026");
		PlsqlPackages.validate(untouched);
	}

	/**
	 * A block's {@code :result} has no type in the dictionary: a {@code LocalDate} is bound as a {@code DATE}, and
	 * Oracle reads the text into it by the session, which Penitent leaves as it is (#199, N6). Measured: the Brazilian
	 * text is a date on a Brazilian session and an error on an American one; the American text a date on both.
	 */
	@Test
	@DisplayName("a block's :result read into a LocalDate: Oracle reads the text by the session, as documented")
	void a_block_reads_by_the_session() {
		try (HikariDataSource america = sessionIn("AMERICA", "AMERICAN");
				HikariDataSource brazil = sessionIn("BRAZIL", "BRAZILIAN PORTUGUESE")) {
			Blocks inAmerica = PlsqlPackages.create(Blocks.class, america);
			Blocks inBrazil = PlsqlPackages.create(Blocks.class, brazil);

			assertThat(inBrazil.brazilianText()).isEqualTo(NOVEMBER_28);
			assertThatThrownBy(inAmerica::brazilianText).isInstanceOf(PlsqlRoutineRaisedException.class)
					.hasMessageContaining("ORA-01843");
			assertThat(inAmerica.americanText()).isEqualTo(NOVEMBER_28);
			assertThat(inBrazil.americanText()).isEqualTo(NOVEMBER_28);
		}
	}

	private static HikariDataSource sessionIn(String territory, String language) {
		HikariDataSource pool = newPool();
		pool.setMaximumPoolSize(2);
		pool.setConnectionInitSql("ALTER SESSION SET NLS_TERRITORY = '" + territory + "' NLS_LANGUAGE = '" + language
				+ "'");
		return pool;
	}
}
