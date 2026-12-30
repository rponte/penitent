package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.zaxxer.hikari.HikariDataSource;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlBoolean;
import io.github.rponte.penitent.PlsqlBoolean.NullAs;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A PL/SQL {@code BOOLEAN} on a database that binds none, Oracle 11.2 (#452): a routine's goes as {@code 1},
 * {@code 0} or {@code NULL}, through a local {@code BOOLEAN} the call's block declares, in every direction; a
 * {@code @PlsqlBlock}'s is refused before the call, naming the way around it, which works on every version.
 *
 * <p>On 11.2 it runs on the database's own connections. From 12c on it runs on connections whose metadata reports
 * 11.2, a pool of their own, which takes the same way, with 11.2's dialect, which reads these routines from
 * {@code ALL_ARGUMENTS} on every version.
 */
class PlsqlBooleanOn11gTest extends OracleIntegrationTest {

	@PlsqlPackage("PBB_PKG")
	interface Flags {
		@PlsqlRoutine("RET") Boolean ret(String w);

		@PlsqlRoutine("RET") @PlsqlBoolean(nullAs = NullAs.FALSE) boolean retOrFalse(String w);

		@PlsqlRoutine("OUT_P") void out(String w, PlsqlOut<Boolean> o);

		@PlsqlRoutine("FLIP") void flip(PlsqlOut<Boolean> o);

		@PlsqlRoutine("SENT") String sent(Boolean p);

		@PlsqlRoutine("SENT") String sentPrimitive(boolean p);

		@PlsqlRoutine("ALL_WAYS") Boolean allWays(Boolean a, String w, PlsqlOut<Boolean> o, PlsqlOut<Boolean> io);

		@PlsqlRoutine("WITH_DEFAULT") String withDefault(String w);
	}

	interface Blocks {
		@PlsqlBlock("begin :result := case when :flag then 'yes' when not :flag then 'no' else 'none' end; end;")
		String describe(Boolean flag);

		@PlsqlBlock("begin :result := :w = 'true'; end;")
		Boolean returned(String w);

		@PlsqlBlock("begin :o := true; end;")
		void out(PlsqlOut<Boolean> o);

		/** The way around the refusal: a number each way, made a BOOLEAN in the block. */
		@PlsqlBlock("declare v boolean := (:flag = 1); begin v := not v;"
				+ " :result := case when v then 1 when not v then 0 end; end;")
		@PlsqlBoolean(trueValue = "1", falseValue = "0")
		Boolean negated(@PlsqlBoolean(trueValue = "1", falseValue = "0") Boolean flag);
	}

	private static final List<Boolean> VALUES = Arrays.asList(true, false, null);

	/** A pool of its own from 12c on, whose connections report 11.2; null on 11.2. */
	private static HikariDataSource pool;

	private static DataSource on11g;

	@BeforeAll
	static void create() throws SQLException {
		if (plsqlBooleanBound()) {
			pool = newPool();
			on11g = OtherVersions.reporting(pool, Map.of("getDatabaseMajorVersion", 11,
					"getDatabaseMinorVersion", 2));
		} else {
			on11g = DATA_SOURCE;
		}
		execute("CREATE OR REPLACE PACKAGE pbb_pkg AS FUNCTION ret(w VARCHAR2) RETURN BOOLEAN;"
				+ " PROCEDURE out_p(w VARCHAR2, o OUT BOOLEAN); PROCEDURE flip(o IN OUT BOOLEAN);"
				+ " FUNCTION sent(p BOOLEAN) RETURN VARCHAR2;"
				+ " FUNCTION all_ways(a BOOLEAN, w VARCHAR2, o OUT BOOLEAN, io IN OUT BOOLEAN) RETURN BOOLEAN;"
				+ " FUNCTION with_default(w VARCHAR2, p BOOLEAN DEFAULT TRUE) RETURN VARCHAR2; END;",
				"CREATE OR REPLACE PACKAGE BODY pbb_pkg AS"
						+ " FUNCTION b(w VARCHAR2) RETURN BOOLEAN IS BEGIN"
						+ " RETURN CASE w WHEN 'true' THEN TRUE WHEN 'false' THEN FALSE END; END;"
						+ " FUNCTION t(p BOOLEAN) RETURN VARCHAR2 IS BEGIN"
						+ " RETURN CASE WHEN p THEN 'TRUE' WHEN NOT p THEN 'FALSE' ELSE 'NULL' END; END;"
						+ " FUNCTION ret(w VARCHAR2) RETURN BOOLEAN IS BEGIN RETURN b(w); END;"
						+ " PROCEDURE out_p(w VARCHAR2, o OUT BOOLEAN) IS BEGIN o := b(w); END;"
						+ " PROCEDURE flip(o IN OUT BOOLEAN) IS BEGIN o := NOT o; END;"
						+ " FUNCTION sent(p BOOLEAN) RETURN VARCHAR2 IS BEGIN RETURN t(p); END;"
						+ " FUNCTION all_ways(a BOOLEAN, w VARCHAR2, o OUT BOOLEAN, io IN OUT BOOLEAN) RETURN BOOLEAN IS"
						+ " BEGIN o := b(w); io := NOT io; RETURN a; END;"
						+ " FUNCTION with_default(w VARCHAR2, p BOOLEAN DEFAULT TRUE) RETURN VARCHAR2 IS BEGIN"
						+ " RETURN w || t(p); END; END;");
	}

	@AfterAll
	static void drop() throws SQLException {
		execute("DROP PACKAGE pbb_pkg");
		if (pool != null) {
			pool.close();
		}
	}

	private static void execute(String... statements) throws SQLException {
		try (Connection c = DATA_SOURCE.getConnection(); Statement s = c.createStatement()) {
			for (String sql : statements) {
				s.execute(sql);
			}
		}
	}

	private final Flags flags = PlsqlPackages.create(Flags.class, on11g);

	private final Blocks blocks = PlsqlPackages.create(Blocks.class, on11g);

	@Test
	@DisplayName("a routine's IN: TRUE, FALSE and NULL reach it, from a Boolean and a boolean")
	void in() {
		assertThat(flags.sent(true)).isEqualTo("TRUE");
		assertThat(flags.sent(false)).isEqualTo("FALSE");
		assertThat(flags.sent(null)).isEqualTo("NULL");
		assertThat(flags.sentPrimitive(true)).isEqualTo("TRUE");
		assertThat(flags.sentPrimitive(false)).isEqualTo("FALSE");
		assertThat(flags.withDefault("d:")).isEqualTo("d:TRUE");
	}

	@Test
	@DisplayName("the call goes through a block, which makes each BOOLEAN from a number and hands it back as one")
	void the_block_sent() {
		String sql = String.join("\n", debugLines(() -> flags.allWays(true, "w", new PlsqlOut<>(), PlsqlOut.of(false))));

		assertThat(sql).contains("penitent_1 BOOLEAN;", "penitent_4 BOOLEAN;", "penitent_r BOOLEAN;",
				"penitent_1 := (? = 1);", "penitent_4 := (? = 1);", "A  => penitent_1,", "O  => penitent_3,",
				"? := CASE WHEN penitent_r THEN 1 WHEN NOT penitent_r THEN 0 END;");
	}

	/** The call log's lines at DEBUG while {@code call} runs, which show the SQL sent. */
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
		return events.list.stream().map(e -> e.getFormattedMessage()).toList();
	}

	@Test
	@DisplayName("a return value and an OUT: TRUE, FALSE and NULL come back, and nullAs applies")
	void out() {
		for (String w : Arrays.asList("true", "false", null)) {
			Boolean expected = w == null ? null : Boolean.valueOf(w);
			assertThat(flags.ret(w)).as(String.valueOf(w)).isEqualTo(expected);
			PlsqlOut<Boolean> o = new PlsqlOut<>();
			flags.out(w, o);
			assertThat(o.get()).as(String.valueOf(w)).isEqualTo(expected);
		}
		assertThat(flags.retOrFalse(null)).isFalse();
	}

	@Test
	@DisplayName("an IN OUT: what the routine makes of TRUE, FALSE and NULL comes back")
	void in_out() {
		for (Boolean sent : VALUES) {
			PlsqlOut<Boolean> o = PlsqlOut.of(sent);
			flags.flip(o);
			assertThat(o.get()).as(String.valueOf(sent)).isEqualTo(sent == null ? null : !sent);
		}
	}

	@Test
	@DisplayName("every way in one call, beside a VARCHAR2, each value kept apart")
	void all_ways() {
		for (Boolean a : VALUES) {
			for (Boolean io : VALUES) {
				PlsqlOut<Boolean> o = new PlsqlOut<>();
				PlsqlOut<Boolean> inOut = PlsqlOut.of(io);
				assertThat(flags.allWays(a, "false", o, inOut)).isEqualTo(a);
				assertThat(o.get()).isFalse();
				assertThat(inOut.get()).isEqualTo(io == null ? null : !io);
			}
		}
	}

	@Test
	@DisplayName("a block's BOOLEAN refused before the call, an IN, a :result and an OUT, naming the way around it")
	void block_refused() {
		String around = "send it as a number, with @PlsqlBoolean(trueValue = \"1\", falseValue = \"0\") on the parameter";
		assertThatThrownBy(() -> blocks.describe(true)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("parameter flag is a PL/SQL BOOLEAN, which Oracle binds from 12c on, and this"
						+ " database is " + reported())
				.hasMessageContaining(around);
		assertThatThrownBy(() -> blocks.returned("true")).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining(":result is a PL/SQL BOOLEAN").hasMessageContaining(around);
		assertThatThrownBy(() -> blocks.out(new PlsqlOut<>())).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("parameter o is a PL/SQL BOOLEAN").hasMessageContaining(around);
	}

	/** The version the refusal names: 11, reported or the database's own. */
	private static String reported() {
		return "Oracle 11";
	}

	@Test
	@DisplayName("the way around it, a number each way, works: TRUE, FALSE and NULL")
	void block_way_around() {
		for (Boolean sent : VALUES) {
			assertThat(blocks.negated(sent)).as(String.valueOf(sent)).isEqualTo(sent == null ? null : !sent);
		}
	}
}
