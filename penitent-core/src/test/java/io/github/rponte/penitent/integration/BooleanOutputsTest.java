package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlBoolean;
import io.github.rponte.penitent.PlsqlBoolean.NullAs;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.exception.PlsqlRoutineRaisedException;

/**
 * A {@code BOOLEAN} that comes back, {@code NULL} included, on every driver and database (#138): a return value, an
 * {@code OUT}, an {@code IN OUT}, several at once next to other parameters, a parameter left to its {@code DEFAULT},
 * and a routine that raises. Driver 23 reads a {@code NULL} as {@code false} before 23ai; the call goes through an
 * anonymous block there, which hands the value back as a number.
 */
class BooleanOutputsTest extends OracleIntegrationTest {

	@PlsqlPackage("BOT_PKG")
	interface Flags {
		@PlsqlRoutine("RET") Boolean ret(String w);

		@PlsqlRoutine("RET") @PlsqlBoolean(nullAs = NullAs.FALSE) boolean retOrFalse(String w);

		@PlsqlRoutine("OUT_P") void out(String w, PlsqlOut<Boolean> o);

		@PlsqlRoutine("INOUT_P") void inOut(PlsqlOut<Boolean> o);

		@PlsqlRoutine("MULTI") Boolean multi(String w, Long a, PlsqlOut<Boolean> o1, PlsqlOut<Boolean> o2,
				PlsqlOut<String> t);

		@PlsqlRoutine("WITH_DEFAULT") Boolean withDefault(String w);

		@PlsqlRoutine("BOOM") Boolean boom();

		@PlsqlRoutine("SENT") String sent(Boolean p);

		/** On a BOOLEAN, the annotation's literals have no effect, and only its nullAs does. */
		@PlsqlRoutine("RET") @PlsqlBoolean(trueValue = "S", falseValue = "N") Boolean retWithLiterals(String w);

		@PlsqlRoutine("RET") @PlsqlBoolean(trueValue = "S", falseValue = "N", nullAs = NullAs.TRUE)
		boolean retWithLiteralsOrTrue(String w);

		@PlsqlRoutine("OUT_P") void outWithLiterals(String w,
				@PlsqlBoolean(trueValue = "S", falseValue = "N", nullAs = NullAs.FALSE) PlsqlOut<Boolean> o);

		@PlsqlRoutine("INOUT_P") void inOutWithLiterals(@PlsqlBoolean(trueValue = "S", falseValue = "N") PlsqlOut<Boolean> o);
	}

	private final Flags flags = pkg(Flags.class);

	private static final List<String> WHICH = Arrays.asList("true", "false", null);

	private static Boolean expected(String which) {
		return which == null ? null : Boolean.valueOf(which);
	}

	@BeforeAll
	static void create() throws SQLException {
		execute("CREATE OR REPLACE PACKAGE bot_pkg AS FUNCTION ret(w VARCHAR2) RETURN BOOLEAN;"
				+ " PROCEDURE out_p(w VARCHAR2, o OUT BOOLEAN); PROCEDURE inout_p(o IN OUT BOOLEAN);"
				+ " FUNCTION multi(w VARCHAR2, a NUMBER, o1 OUT BOOLEAN, o2 IN OUT BOOLEAN, t OUT VARCHAR2) RETURN BOOLEAN;"
				+ " FUNCTION with_default(w VARCHAR2, d NUMBER DEFAULT 5) RETURN BOOLEAN; FUNCTION boom RETURN BOOLEAN;"
				+ " FUNCTION sent(p BOOLEAN) RETURN VARCHAR2; END;",
				"CREATE OR REPLACE PACKAGE BODY bot_pkg AS"
						+ " FUNCTION b(w VARCHAR2) RETURN BOOLEAN IS BEGIN"
						+ " RETURN CASE w WHEN 'true' THEN TRUE WHEN 'false' THEN FALSE END; END;"
						+ " FUNCTION ret(w VARCHAR2) RETURN BOOLEAN IS BEGIN RETURN b(w); END;"
						+ " PROCEDURE out_p(w VARCHAR2, o OUT BOOLEAN) IS BEGIN o := b(w); END;"
						+ " PROCEDURE inout_p(o IN OUT BOOLEAN) IS BEGIN NULL; END;"
						+ " FUNCTION multi(w VARCHAR2, a NUMBER, o1 OUT BOOLEAN, o2 IN OUT BOOLEAN, t OUT VARCHAR2)"
						+ " RETURN BOOLEAN IS BEGIN o1 := b(w); t := 'a=' || a; RETURN b(w); END;"
						+ " FUNCTION with_default(w VARCHAR2, d NUMBER DEFAULT 5) RETURN BOOLEAN IS BEGIN"
						+ " RETURN CASE WHEN d = 5 THEN b(w) END; END;"
						+ " FUNCTION boom RETURN BOOLEAN IS BEGIN RAISE_APPLICATION_ERROR(-20001, 'boom'); END;"
						+ " FUNCTION sent(p BOOLEAN) RETURN VARCHAR2 IS BEGIN"
						+ " RETURN CASE WHEN p THEN 'TRUE' WHEN NOT p THEN 'FALSE' ELSE 'NULL' END; END; END;");
	}

	@AfterAll
	static void drop() throws SQLException {
		execute("DROP PACKAGE bot_pkg");
	}

	private static void execute(String... statements) throws SQLException {
		try (Connection c = DATA_SOURCE.getConnection(); Statement s = c.createStatement()) {
			for (String sql : statements) {
				s.execute(sql);
			}
		}
	}

	@Test
	@DisplayName("a return value: TRUE, FALSE and NULL")
	void return_value() {
		for (String w : WHICH) {
			assertThat(flags.ret(w)).as(String.valueOf(w)).isEqualTo(expected(w));
		}
		assertThat(flags.retOrFalse(null)).isFalse();
	}

	@Test
	@DisplayName("an OUT: TRUE, FALSE and NULL")
	void out() {
		for (String w : WHICH) {
			PlsqlOut<Boolean> o = new PlsqlOut<>();
			flags.out(w, o);
			assertThat(o.get()).as(String.valueOf(w)).isEqualTo(expected(w));
		}
	}

	@Test
	@DisplayName("an IN OUT the routine leaves: what was sent comes back, NULL included")
	void in_out() {
		for (Boolean sent : Arrays.asList(true, false, null)) {
			PlsqlOut<Boolean> o = PlsqlOut.of(sent);
			flags.inOut(o);
			assertThat(o.get()).as(String.valueOf(sent)).isEqualTo(sent);
		}
	}

	@Test
	@DisplayName("a return value, an OUT and an IN OUT at once, next to a NUMBER in and a VARCHAR2 out")
	void several_at_once() {
		for (String w : WHICH) {
			for (Boolean sent : Arrays.asList(true, false, null)) {
				PlsqlOut<Boolean> o1 = new PlsqlOut<>();
				PlsqlOut<Boolean> o2 = PlsqlOut.of(sent);
				PlsqlOut<String> t = new PlsqlOut<>();
				Boolean returned = flags.multi(w, 7L, o1, o2, t);
				String what = w + "/" + sent;
				assertThat(returned).as(what).isEqualTo(expected(w));
				assertThat(o1.get()).as(what).isEqualTo(expected(w));
				assertThat(o2.get()).as(what).isEqualTo(sent);
				assertThat(t.get()).as(what).isEqualTo("a=7");
			}
		}
	}

	@Test
	@DisplayName("a parameter left to its DEFAULT")
	void default_left_out() {
		for (String w : WHICH) {
			assertThat(flags.withDefault(w)).as(String.valueOf(w)).isEqualTo(expected(w));
		}
	}

	@Test
	@DisplayName("a routine that raises: its error, with its code")
	void raises() {
		assertThatThrownBy(flags::boom).isInstanceOf(PlsqlRoutineRaisedException.class)
				.satisfies(e -> assertThat(((PlsqlRoutineRaisedException) e).getCode()).isEqualTo(20001))
				.hasMessageContaining("boom");
	}

	@Test
	@DisplayName("a BOOLEAN that only goes in, NULL included")
	void in_only() {
		assertThat(flags.sent(true)).isEqualTo("TRUE");
		assertThat(flags.sent(false)).isEqualTo("FALSE");
		assertThat(flags.sent(null)).isEqualTo("NULL");
	}

	@Test
	@DisplayName("the call log shows the SQL that was sent: the block, one statement per line, where it is used")
	void the_log_shows_the_sql_sent() {
		List<String> lines = debugLines(() -> flags.multi("true", 7L, new PlsqlOut<>(), PlsqlOut.of(null),
				new PlsqlOut<>()));

		String debug = "DEBUG " + " ".repeat(22);
		List<String> sql = lines.stream().dropWhile(l -> !l.startsWith("DEBUG -> SQL"))
				.takeWhile(l -> !l.startsWith("DEBUG <-")).toList();
		// a block, where the driver misreads a null BOOLEAN that comes back, and on 11.2, which binds none (#452)
		if (nullBooleanOutputMisread() || !plsqlBooleanBound()) {
			assertThat(sql).containsExactly(
					"DEBUG -> SQL              : DECLARE",
					debug + "  penitent_3 BOOLEAN;",
					debug + "  penitent_4 BOOLEAN;",
					debug + "  penitent_r BOOLEAN;",
					debug + "BEGIN",
					debug + "  penitent_4 := (? = 1);",
					debug + "  penitent_r := PENITENT_IT_CORE.BOT_PKG.MULTI(",
					debug + "    W  => ?,",
					debug + "    A  => ?,",
					debug + "    O1 => penitent_3,",
					debug + "    O2 => penitent_4,",
					debug + "    T  => ?",
					debug + "  );",
					debug + "  ? := CASE WHEN penitent_r THEN 1 WHEN NOT penitent_r THEN 0 END;",
					debug + "  ? := CASE WHEN penitent_3 THEN 1 WHEN NOT penitent_3 THEN 0 END;",
					debug + "  ? := CASE WHEN penitent_4 THEN 1 WHEN NOT penitent_4 THEN 0 END;",
					debug + "END;");
		} else {
			assertThat(sql).containsExactly(
					"DEBUG -> SQL              : {? = call PENITENT_IT_CORE.BOT_PKG.MULTI(",
					debug + "  W  => ?,",
					debug + "  A  => ?,",
					debug + "  O1 => ?,",
					debug + "  O2 => ?,",
					debug + "  T  => ?",
					debug + ")}");
		}
	}

	private static List<String> debugLines(Runnable call) {
		ch.qos.logback.classic.Logger logger = (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory
				.getLogger("io.github.rponte.penitent.call");
		ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> events =
				new ch.qos.logback.core.read.ListAppender<>();
		ch.qos.logback.classic.Level level = logger.getLevel();
		events.start();
		logger.addAppender(events);
		logger.setLevel(ch.qos.logback.classic.Level.DEBUG);
		try {
			call.run();
		} finally {
			logger.detachAppender(events);
			logger.setLevel(level);
		}
		return events.list.stream().map(e -> e.getLevel() + " " + e.getFormattedMessage()).toList();
	}

	@Test
	@DisplayName("@PlsqlBoolean on a BOOLEAN: its literals have no effect, its nullAs does, both ways")
	void annotation_on_a_boolean() {
		assertThat(flags.retWithLiterals("true")).isTrue();
		assertThat(flags.retWithLiterals("false")).isFalse();
		assertThat(flags.retWithLiterals(null)).isNull();
		assertThat(flags.retWithLiteralsOrTrue(null)).isTrue();
		assertThat(flags.retWithLiteralsOrTrue("false")).isFalse();
		PlsqlOut<Boolean> out = new PlsqlOut<>();
		flags.outWithLiterals(null, out);
		assertThat(out.get()).isFalse();
		flags.outWithLiterals("true", out);
		assertThat(out.get()).isTrue();
		for (Boolean sent : Arrays.asList(true, false, null)) {
			PlsqlOut<Boolean> inOut = PlsqlOut.of(sent);
			flags.inOutWithLiterals(inOut);
			assertThat(inOut.get()).as(String.valueOf(sent)).isEqualTo(sent);
		}
	}

	@Test
	@DisplayName("validate passes")
	void validate() {
		PlsqlPackages.validate(flags);
	}
}
