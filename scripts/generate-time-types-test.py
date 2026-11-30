#!/usr/bin/env python3
# Generates penitent-core's TimeTypesMatrixTest: LocalTime, OffsetTime, java.sql.Time and java.sql.Date against every
# Oracle date type, through every path a value takes (#204). Run from the repository's root, after changing the matrix:
#
#     python3 scripts/generate-time-types-test.py
TIMES = [("LocalTime", "java.time.LocalTime", "LocalTime"), ("OffsetTime", "java.time.OffsetTime", "OffsetTime"),
         ("SqlTime", "java.sql.Time", "Time")]
DATES = [("SqlDate", "java.sql.Date"), ("LocalDate", "java.time.LocalDate")]
SOURCES = [("dte", "DATE"), ("ts", "TIMESTAMP"), ("tz", "TIMESTAMP WITH TIME ZONE"),
           ("ltz", "TIMESTAMP WITH LOCAL TIME ZONE")]
VALUES = {"dte": ["TO_DATE('2026-11-28 13:45:07', 'YYYY-MM-DD HH24:MI:SS')", "DATE '2026-11-28'", "DATE '2018-11-04'"],
          "ts": ["TIMESTAMP '2026-11-28 13:45:07.5'", "TIMESTAMP '2026-11-28 00:00:00'", "TIMESTAMP '2018-11-04 00:30:00'"],
          "tz": ["TIMESTAMP '2026-11-28 13:45:07 -03:00'", "TIMESTAMP '2026-11-28 00:00:00 America/Sao_Paulo'",
                 "TIMESTAMP '2018-11-04 01:00:00 America/Sao_Paulo'"],
          "ltz": ["TIMESTAMP '2026-11-28 16:45:07 +00:00'", "TIMESTAMP '2026-11-28 03:00:00 +00:00'",
                  "TIMESTAMP '2018-11-04 04:00:00 +00:00'"]}
SENT = {"LocalTime": "LocalTime.of(13, 45, 7)", "OffsetTime": "OffsetTime.of(13, 45, 7, 0, ZoneOffset.ofHours(-3))",
        "SqlTime": "java.sql.Time.valueOf(\"13:45:07\")", "SqlDate": "java.sql.Date.valueOf(\"2018-11-04\")",
        "LocalDate": "LocalDate.of(2018, 11, 4)"}

def cap(s):
    return s[0].upper() + s[1:]

def jstr(s):
    return s.replace('\\', '\\\\').replace('"', '\\"')

spec, body, types, drops = ["calls NUMBER := 0;"], [], [], ["DROP PACKAGE ttm_pkg"]
for k, t in SOURCES:
    cases = " ".join(f"WHEN {i + 1} THEN {v}" for i, v in enumerate(VALUES[k]))
    fmt = "'YYYY-MM-DD HH24:MI:SS'" if k == "dte" else "'YYYY-MM-DD HH24:MI:SS.FF TZR'"
    types += [f"CREATE TYPE ttm_{k}_t AS OBJECT (v {t})", f"CREATE TYPE ttm_{k}_list AS TABLE OF {t}"]
    drops += [f"DROP TYPE ttm_{k}_t FORCE", f"DROP TYPE ttm_{k}_list FORCE"]
    spec.append(f"TYPE rec_{k} IS RECORD (v {t}); FUNCTION r_{k}(c NUMBER) RETURN {t};"
                f" PROCEDURE o_{k}(c NUMBER, p OUT {t}); PROCEDURE io_{k}(p IN OUT {t}); FUNCTION i_{k}(p {t}) RETURN VARCHAR2;"
                f" FUNCTION l_{k}(c NUMBER) RETURN ttm_{k}_list; FUNCTION li_{k}(p ttm_{k}_list) RETURN VARCHAR2;"
                f" FUNCTION obj_{k}(c NUMBER) RETURN ttm_{k}_t; FUNCTION oi_{k}(p ttm_{k}_t) RETURN VARCHAR2;"
                f" FUNCTION rec_of_{k}(c NUMBER) RETURN rec_{k}; FUNCTION cur_{k}(c NUMBER) RETURN SYS_REFCURSOR;")
    body.append(f"FUNCTION r_{k}(c NUMBER) RETURN {t} IS BEGIN calls := calls + 1; RETURN CASE c {cases} END; END;"
                f" PROCEDURE o_{k}(c NUMBER, p OUT {t}) IS BEGIN p := r_{k}(c); END;"
                f" PROCEDURE io_{k}(p IN OUT {t}) IS BEGIN calls := calls + 1; p := p + 1; END;"
                f" FUNCTION i_{k}(p {t}) RETURN VARCHAR2 IS BEGIN calls := calls + 1; RETURN TO_CHAR(p, {fmt}); END;"
                f" FUNCTION l_{k}(c NUMBER) RETURN ttm_{k}_list IS BEGIN RETURN ttm_{k}_list(r_{k}(c)); END;"
                f" FUNCTION li_{k}(p ttm_{k}_list) RETURN VARCHAR2 IS BEGIN RETURN i_{k}(p(1)); END;"
                f" FUNCTION obj_{k}(c NUMBER) RETURN ttm_{k}_t IS BEGIN RETURN ttm_{k}_t(r_{k}(c)); END;"
                f" FUNCTION oi_{k}(p ttm_{k}_t) RETURN VARCHAR2 IS BEGIN RETURN i_{k}(p.v); END;"
                f" FUNCTION rec_of_{k}(c NUMBER) RETURN rec_{k} IS r rec_{k}; BEGIN r.v := r_{k}(c); RETURN r; END;"
                f" FUNCTION cur_{k}(c NUMBER) RETURN SYS_REFCURSOR IS x SYS_REFCURSOR; BEGIN calls := calls + 1;"
                f" OPEN x FOR SELECT ttm_pkg.r_{k}(c) v FROM dual; RETURN x; END;")

L = []
w = L.append
w("""package io.github.rponte.penitent.integration;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.TimeZone;

import org.assertj.core.api.SoftAssertions;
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
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * LocalTime, OffsetTime, java.sql.Time and java.sql.Date against a DATE, a TIMESTAMP, a TIMESTAMP WITH TIME ZONE and
 * a TIMESTAMP WITH LOCAL TIME ZONE, through every path a value takes, with three values each, the day São Paulo has
 * no midnight among them, on a session in UTC and one in São Paulo, with the JVM in São Paulo (#204). A time of day
 * is refused everywhere, before the call where the types are known before it. A java.sql.Date gives what a LocalDate
 * gives, in every cell: the same value, or the same refusal.
 *
 * <p>Generated by {@code scripts/generate-time-types-test.py}; change the script, not this file.
 */
class TimeTypesMatrixTest extends OracleIntegrationTest {
""")
for n, t in [(n, t) for n, t, _ in TIMES] + DATES:
    for k, _ in SOURCES:
        w(f"\tpublic record Obj{cap(k)}{n}({t} v) {{\n\t}}\n")
    w(f'\t@PlsqlPackage("TTM_PKG")\n\tinterface P{n} {{')
    for k, _ in SOURCES:
        K = cap(k)
        w(f'\t\t@PlsqlRoutine("R_{k.upper()}")\n\t\t{t} ret{K}(int c);\n')
        w(f'\t\t@PlsqlRoutine("O_{k.upper()}")\n\t\tvoid out{K}(int c, PlsqlOut<{t}> p);\n')
        w(f'\t\t@PlsqlRoutine("IO_{k.upper()}")\n\t\tvoid inOut{K}(PlsqlOut<{t}> p);\n')
        w(f'\t\t@PlsqlRoutine("I_{k.upper()}")\n\t\tString in{K}({t} p);\n')
        w(f'\t\t@PlsqlRoutine("L_{k.upper()}")\n\t\tList<{t}> elements{K}(int c);\n')
        w(f'\t\t@PlsqlRoutine("LI_{k.upper()}")\n\t\tString elementsIn{K}(List<{t}> p);\n')
        w(f'\t\t@PlsqlRoutine("OBJ_{k.upper()}")\n\t\tObj{K}{n} attribute{K}(int c);\n')
        w(f'\t\t@PlsqlRoutine("OI_{k.upper()}")\n\t\tString attributeIn{K}(Obj{K}{n} p);\n')
        w(f'\t\t@PlsqlRoutine("REC_OF_{k.upper()}")\n\t\tObj{K}{n} field{K}(int c);\n')
        w(f'\t\t@PlsqlRoutine("CUR_{k.upper()}")\n\t\tList<Obj{K}{n}> column{K}(int c);\n')
        w(f'\t\t@PlsqlRoutine("CUR_{k.upper()}")\n\t\tList<{t}> singleColumn{K}(int c);\n')
    w("\t}\n")
    w(f"\tinterface B{n} {{")
    for k, _ in SOURCES:
        K = cap(k)
        w(f'\t\t@PlsqlBlock("begin :result := ttm_pkg.r_{k}(:c); end;")\n\t\t{t} result{K}(int c);\n')
        w(f'\t\t@PlsqlBlock("begin :result := ttm_pkg.i_{k}(:p); end;")\n\t\tString bind{K}({t} p);\n')
    w("\t}\n")
w("\tprivate static final String[] DROPS = { " + ", ".join(f'"{d}"' for d in drops) + " };\n")
w("""	private static TimeZone original;
	private static HikariDataSource utc;
	private static HikariDataSource saoPaulo;

	@BeforeAll
	static void create() {
		ddl(DROPS);""")
w("\t\tddl(" + ",\n\t\t\t\t".join(f'"{jstr(x)}"' for x in types) + ");")
w('\t\tddl("CREATE PACKAGE ttm_pkg AS"\n' + "\n".join(f'\t\t\t\t+ " {jstr(x)}"' for x in spec) + '\n\t\t\t\t+ " END;",')
w('\t\t\t\t"CREATE PACKAGE BODY ttm_pkg AS"\n' + "\n".join(f'\t\t\t\t+ " {jstr(x)}"' for x in body) + '\n\t\t\t\t+ " END;");')
w("""		original = TimeZone.getDefault();
		// a zone without a midnight on 2018-11-04, for every value made and connection opened from now on
		TimeZone.setDefault(TimeZone.getTimeZone("America/Sao_Paulo"));
		utc = pool("ALTER SESSION SET NLS_TERRITORY = 'AMERICA' TIME_ZONE = 'UTC'");
		saoPaulo = pool("ALTER SESSION SET NLS_TERRITORY = 'BRAZIL' TIME_ZONE = 'America/Sao_Paulo'");
	}

	@AfterAll
	static void drop() {
		utc.close();
		saoPaulo.close();
		TimeZone.setDefault(original);
		ddl(DROPS);
	}

	private static HikariDataSource pool(String init) {
		HikariDataSource pool = newPool();
		pool.setMaximumPoolSize(1);
		pool.setConnectionInitSql(init);
		return pool;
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

	private static int calls(HikariDataSource session) {
		try (Connection c = session.getConnection(); CallableStatement call = c.prepareCall("begin ? := ttm_pkg.calls; end;")) {
			call.registerOutParameter(1, java.sql.Types.INTEGER);
			call.execute();
			return call.getInt(1);
		} catch (SQLException e) {
			throw new IllegalStateException(e);
		}
	}

	private static List<Method> methodsOf(Class<?> type) {
		List<Method> methods = new ArrayList<>(List.of(type.getDeclaredMethods()));
		methods.sort(java.util.Comparator.comparing(Method::getName));
		return methods;
	}

	/** The arguments of {@code method}: the case, or the value to send, in a holder, a list or a record as declared. */
	private static Object[] arguments(Method method, int c, Object sent) throws ReflectiveOperationException {
		Object[] args = new Object[method.getParameterCount()];
		Class<?>[] types = method.getParameterTypes();
		for (int i = 0; i < args.length; i++) {
			if (types[i] == int.class) {
				args[i] = c;
			} else if (types[i] == PlsqlOut.class) {
				args[i] = method.getName().startsWith("inOut") ? PlsqlOut.of(sent) : new PlsqlOut<>();
			} else if (types[i] == List.class) {
				args[i] = List.of(sent);
			} else if (types[i].isRecord()) {
				args[i] = types[i].getDeclaredConstructors()[0].newInstance(sent);
			} else {
				args[i] = sent;
			}
		}
		return args;
	}

	/** What a call gives, with java.sql.Date and LocalDate written alike: a value's day, or the refusal. */
	private static String outcome(Object proxy, Method method, int c, Object sent) {
		try {
			Object[] args = arguments(method, c, sent);
			Object value;
			try {
				value = method.invoke(proxy, args);
			} catch (InvocationTargetException e) {
				throw e.getCause();
			}
			for (Object arg : args) {
				if (arg instanceof PlsqlOut<?> out) {
					value = out.get();
				}
			}
			if (value instanceof List<?> list) {
				value = list.isEmpty() ? null : list.get(0);
			}
			if (value instanceof Record record) {
				value = record.getClass().getRecordComponents()[0].getAccessor().invoke(record);
			}
			if (value instanceof java.sql.Date date) {
				value = date.toLocalDate();
			}
			return value == null ? "null" : value.getClass().getSimpleName().replace("LocalDate", "Day") + " " + value;
		} catch (PlsqlMappingException e) {
			return "refused: " + e.getMessage().replaceAll("^\\\\w+\\\\([^)]*\\\\): ", "")
					.replace("LocalDate", "Day").replace("SqlDate", "Day").replace("Date", "Day");
		} catch (Throwable e) {
			return "! " + e;
		}
	}
""")
for n, t, simple in TIMES:
    w(f"""	@Test
	@DisplayName("{t} against every date type, in every path: refused, before the call where the types are known")
	void {n[0].lower() + n[1:]}_is_refused_everywhere() {{
		SoftAssertions softly = new SoftAssertions();
		for (HikariDataSource session : List.of(utc, saoPaulo)) {{
			for (Object proxy : List.of(PlsqlPackages.create(P{n}.class, session), PlsqlPackages.create(B{n}.class, session))) {{
				for (Method method : methodsOf(proxy.getClass().getInterfaces()[0])) {{
					int before = calls(session);
					String outcome = outcome(proxy, method, 1, {SENT[n]});
					String cell = method.getName() + (session == utc ? ", UTC" : ", Sao Paulo");
					softly.assertThat(outcome).as(cell).startsWith("refused: ").contains("{simple}");
					if (!method.getName().startsWith("column") && !method.getName().startsWith("singleColumn")) {{
						softly.assertThat(calls(session)).as(cell + ": the routine did not run").isEqualTo(before);
					}}
				}}
			}}
		}}
		softly.assertAll();
	}}
""")
w(f"""	@Test
	@DisplayName("java.sql.Date against every date type, in every path, with every value: what a LocalDate gives")
	void a_sql_date_gives_what_a_local_date_gives() {{
		SoftAssertions softly = new SoftAssertions();
		for (HikariDataSource session : List.of(utc, saoPaulo)) {{
			List<Object[]> pairs = List.of(
					new Object[] {{ PlsqlPackages.create(PSqlDate.class, session), PlsqlPackages.create(PLocalDate.class, session) }},
					new Object[] {{ PlsqlPackages.create(BSqlDate.class, session), PlsqlPackages.create(BLocalDate.class, session) }});
			for (Object[] pair : pairs) {{
				for (Method method : methodsOf(pair[0].getClass().getInterfaces()[0])) {{
					Method same = methodOf(pair[1], method.getName());
					for (int c = 1; c <= 3; c++) {{
						String cell = method.getName() + ", case " + c + (session == utc ? ", UTC" : ", Sao Paulo");
						softly.assertThat(outcome(pair[0], method, c, {SENT["SqlDate"]})).as(cell)
								.isEqualTo(outcome(pair[1], same, c, {SENT["LocalDate"]}));
					}}
				}}
			}}
		}}
		softly.assertAll();
	}}

	private static Method methodOf(Object proxy, String name) {{
		for (Method method : proxy.getClass().getInterfaces()[0].getDeclaredMethods()) {{
			if (method.getName().equals(name)) {{
				return method;
			}}
		}}
		throw new IllegalArgumentException(name);
	}}
}}
""")
open("penitent-core/src/test/java/io/github/rponte/penitent/integration/TimeTypesMatrixTest.java", "w").write("\n".join(L))
