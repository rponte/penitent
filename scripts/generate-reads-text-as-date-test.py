#!/usr/bin/env python3
# Generates penitent-core's ReadsTextAsDateTest: every Oracle text type read into every Java date and time type,
# through every path a value takes (#199). Run from the repository's root, after changing the matrix:
#
#     python3 scripts/generate-reads-text-as-date-test.py
JAVA = [("LocalDate", "java.time.LocalDate"), ("LocalDateTime", "java.time.LocalDateTime"),
        ("LocalTime", "java.time.LocalTime"), ("OffsetDateTime", "java.time.OffsetDateTime"),
        ("OffsetTime", "java.time.OffsetTime"), ("ZonedDateTime", "java.time.ZonedDateTime"),
        ("Instant", "java.time.Instant"), ("UtilDate", "java.util.Date"), ("SqlDate", "java.sql.Date"),
        ("SqlTime", "java.sql.Time"), ("Timestamp", "java.sql.Timestamp")]
# (key, PL/SQL type in a declaration, in a spec, as the message shows it with its article, value)
SCALARS = [("vc", "VARCHAR2(40)", "VARCHAR2", "a VARCHAR2", "'2026-11-28T13:45:07'"),
           ("ch", "CHAR(40)", "CHAR", "a CHAR", "'2026-11-28T13:45:07'"),
           ("nvc", "NVARCHAR2(40)", "NVARCHAR2", "an NVARCHAR2", "N'2026-11-28T13:45:07'"),
           ("cl", "CLOB", "CLOB", "a CLOB", "TO_CLOB('2026-11-28T13:45:07')"),
           ("nch", "NCHAR(40)", "NCHAR", "an NCHAR", "N'2026-11-28T13:45:07'"),
           ("ncl", "NCLOB", "NCLOB", "an NCLOB", "TO_NCLOB('2026-11-28T13:45:07')")]
COMPOSITE = SCALARS[:4]
# not scalars Penitent maps: a single-column cursor reads them as a bean, a defect of its own, outside #199
UNSUPPORTED = {"LocalTime", "OffsetTime", "SqlDate", "SqlTime"}

def cap(s):
    return s[0].upper() + s[1:]

spec, body = [], []
spec.append("calls NUMBER := 0;")
for k, decl, sp, _, v in SCALARS:
    spec.append(f"FUNCTION ret_{k}(p_null NUMBER) RETURN {sp};")
    spec.append(f"PROCEDURE out_{k}(p_null NUMBER, p_value OUT {sp});")
    spec.append(f"PROCEDURE inout_{k}(p_value IN OUT {sp});")
    body.append(f"FUNCTION ret_{k}(p_null NUMBER) RETURN {sp} IS BEGIN calls := calls + 1;"
                f" RETURN CASE WHEN p_null = 1 THEN NULL ELSE {v} END; END;")
    body.append(f"PROCEDURE out_{k}(p_null NUMBER, p_value OUT {sp}) IS BEGIN p_value := ret_{k}(p_null); END;")
    body.append(f"PROCEDURE inout_{k}(p_value IN OUT {sp}) IS BEGIN calls := calls + 1; END;")
attrs = ", ".join(f"{k} {decl}" for k, decl, *_ in COMPOSITE)
nulls = ", ".join("NULL" for _ in COMPOSITE)
vals = ", ".join(v for *_, v in COMPOSITE)
spec.append(f"TYPE rec_t IS RECORD ({attrs});")
spec.append("TYPE vc_idx IS TABLE OF VARCHAR2(40) INDEX BY PLS_INTEGER;")
spec.append("FUNCTION obj(p_null NUMBER) RETURN rtx_t; FUNCTION outer_obj(p_null NUMBER) RETURN rtx_outer_t;"
            " FUNCTION rec_of(p_null NUMBER) RETURN rec_t; FUNCTION arr(p_null NUMBER) RETURN rtx_vc_arr;"
            " FUNCTION idx(p_null NUMBER) RETURN vc_idx; FUNCTION holder(p_null NUMBER) RETURN rtx_holder_t;"
            " FUNCTION cur(p_null NUMBER) RETURN SYS_REFCURSOR;"
            " PROCEDURE cur_out(p_null NUMBER, p_rows OUT SYS_REFCURSOR);"
            " FUNCTION cur_one(p_null NUMBER) RETURN SYS_REFCURSOR; FUNCTION cur_empty RETURN SYS_REFCURSOR;")
for k, *_ in COMPOSITE:
    spec.append(f"FUNCTION list_{k}(p_null NUMBER) RETURN rtx_{k}_list;")
    body.append(f"FUNCTION list_{k}(p_null NUMBER) RETURN rtx_{k}_list IS BEGIN calls := calls + 1;"
                f" RETURN rtx_{k}_list(ret_{k}(p_null)); END;")
body.append(f"FUNCTION obj(p_null NUMBER) RETURN rtx_t IS BEGIN calls := calls + 1;"
            f" RETURN CASE WHEN p_null = 1 THEN rtx_t({nulls}) ELSE rtx_t({vals}) END; END;")
body.append("FUNCTION outer_obj(p_null NUMBER) RETURN rtx_outer_t IS BEGIN RETURN rtx_outer_t(obj(p_null)); END;")
body.append("FUNCTION rec_of(p_null NUMBER) RETURN rec_t IS r rec_t; BEGIN calls := calls + 1;"
            + "".join(f" r.{k} := ret_{k}(p_null);" for k, *_ in COMPOSITE) + " RETURN r; END;")
body.append("FUNCTION arr(p_null NUMBER) RETURN rtx_vc_arr IS BEGIN calls := calls + 1;"
            " RETURN rtx_vc_arr(ret_vc(p_null)); END;")
body.append("FUNCTION idx(p_null NUMBER) RETURN vc_idx IS r vc_idx; BEGIN calls := calls + 1;"
            " r(1) := ret_vc(p_null); RETURN r; END;")
body.append("FUNCTION holder(p_null NUMBER) RETURN rtx_holder_t IS BEGIN calls := calls + 1;"
            " RETURN rtx_holder_t(rtx_vc_list(ret_vc(p_null))); END;")
# each column of its own type: a CHAR function's value is a VARCHAR2 in a query, unless cast
sel = ", ".join(f"CAST(rtx_pkg.ret_{k}(p_null) AS {decl}) {k}" if decl != "CLOB" else f"rtx_pkg.ret_{k}(p_null) {k}"
                for k, decl, *_ in COMPOSITE)
body.append(f"FUNCTION cur(p_null NUMBER) RETURN SYS_REFCURSOR IS c SYS_REFCURSOR; BEGIN calls := calls + 1;"
            f" OPEN c FOR SELECT {sel} FROM dual; RETURN c; END;")
body.append("PROCEDURE cur_out(p_null NUMBER, p_rows OUT SYS_REFCURSOR) IS BEGIN p_rows := cur(p_null); END;")
body.append("FUNCTION cur_one(p_null NUMBER) RETURN SYS_REFCURSOR IS c SYS_REFCURSOR; BEGIN calls := calls + 1;"
            " OPEN c FOR SELECT rtx_pkg.ret_vc(p_null) vc FROM dual; RETURN c; END;")
body.append(f"FUNCTION cur_empty RETURN SYS_REFCURSOR IS c SYS_REFCURSOR; BEGIN calls := calls + 1;"
            f" OPEN c FOR SELECT {sel.replace('p_null', '0')} FROM dual WHERE 1 = 0; RETURN c; END;")

def jstr(s):
    return s.replace('\\', '\\\\').replace('"', '\\"')

def chunks(parts, indent):
    out = []
    for p in parts:
        out.append(f'{indent}+ " {jstr(p)}"')
    return "\n".join(out)

L = []
w = L.append
w("""package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * An Oracle text, a {@code VARCHAR2}, a {@code CHAR}, an {@code NVARCHAR2}, a {@code CLOB}, an {@code NCHAR} or an
 * {@code NCLOB}, read into a Java date or time (#199): refused whatever its text, {@code NULL} included, as a date or
 * a time sent to a text is, since only the developer knows the text's format. Before, a return value or an {@code OUT}
 * read into a {@code LocalDate} or a {@code LocalDateTime} was read by the driver, which dropped a time and an offset
 * without a word, and failed on any other text with an error of its own; every other path refused it by its value.
 *
 * <p>Generated by {@code scripts/generate-reads-text-as-date-test.py}, as a matrix: every text type, every Java date
 * and time type, every path the value can take; change the script, not this file. Where the
 * Oracle type is known before the call, the routine does not run, as {@code RTX_PKG.CALLS} shows; a cursor's columns
 * are known only once it is open, so a cursor is refused then, by its column's type, whether it has rows or none.
 */
class ReadsTextAsDateTest extends OracleIntegrationTest {
""")
for j, t in JAVA:
    for k, *_ in COMPOSITE:
        others = ", ".join(f"{t if kk == k else 'String'} {kk}" for kk, *_ in COMPOSITE)
        w(f"\trecord Obj{cap(k)}{j}({others}) {{\n\t}}\n")
        w(f"\trecord Outer{cap(k)}{j}(Obj{cap(k)}{j} inner) {{\n\t}}\n")
        w(f"\tpublic static class Bean{cap(k)}{j} {{\n" + "".join(
            f"\t\tprivate {t if kk == k else 'String'} {kk};\n\n"
            f"\t\tpublic void set{cap(kk)}({t if kk == k else 'String'} value) {{\n\t\t\tthis.{kk} = value;\n\t\t}}\n\n"
            f"\t\tpublic {t if kk == k else 'String'} get{cap(kk)}() {{\n\t\t\treturn {kk};\n\t\t}}\n"
            + ("\n" if kk != COMPOSITE[-1][0] else "") for kk, *_ in COMPOSITE) + "\t}\n")
    w(f"\trecord Holder{j}(List<{t}> items) {{\n\t}}\n")
    w(f"\trecord One{j}({t} vc) {{\n\t}}\n")
    w(f'\t@PlsqlPackage("RTX_PKG")\n\tinterface {j}Reads {{')
    for k, *_ in SCALARS:
        w(f'\t\t@PlsqlRoutine("RET_{k.upper()}")\n\t\t{t} ret{cap(k)}(int pNull);\n')
        w(f'\t\t@PlsqlRoutine("OUT_{k.upper()}")\n\t\tvoid out{cap(k)}(int pNull, PlsqlOut<{t}> pValue);\n')
        w(f'\t\t@PlsqlRoutine("INOUT_{k.upper()}")\n\t\tvoid inout{cap(k)}(PlsqlOut<{t}> pValue);\n')
    if j == "LocalDate":
        for k, *_ in SCALARS:
            w(f'\t\t@PlsqlRoutine("RET_{k.upper()}")\n\t\tOptional<{t}> optional{cap(k)}(int pNull);\n')
    for k, *_ in COMPOSITE:
        w(f'\t\t@PlsqlRoutine("OBJ")\n\t\tObj{cap(k)}{j} obj{cap(k)}(int pNull);\n')
        w(f'\t\t@PlsqlRoutine("OUTER_OBJ")\n\t\tOuter{cap(k)}{j} outer{cap(k)}(int pNull);\n')
        w(f'\t\t@PlsqlRoutine("REC_OF")\n\t\tObj{cap(k)}{j} rec{cap(k)}(int pNull);\n')
        w(f'\t\t@PlsqlRoutine("LIST_{k.upper()}")\n\t\tList<{t}> list{cap(k)}(int pNull);\n')
    w(f'\t\t@PlsqlRoutine("ARR")\n\t\tList<{t}> arrVc(int pNull);\n')
    w(f'\t\t@PlsqlRoutine("IDX")\n\t\tList<{t}> idxVc(int pNull);\n')
    w(f'\t\t@PlsqlRoutine("HOLDER")\n\t\tHolder{j} holderVc(int pNull);\n')
    w("\t}\n")
    w(f'\t@PlsqlPackage("RTX_PKG")\n\tinterface {j}Cursors {{')
    for k, *_ in COMPOSITE:
        w(f'\t\t@PlsqlRoutine("CUR")\n\t\tList<Obj{cap(k)}{j}> cur{cap(k)}(int pNull);\n')
        w(f'\t\t@PlsqlRoutine("CUR")\n\t\tList<Bean{cap(k)}{j}> bean{cap(k)}(int pNull);\n')
        w(f'\t\t@PlsqlRoutine("CUR_OUT")\n\t\tvoid curOut{cap(k)}(int pNull, PlsqlOut<List<Obj{cap(k)}{j}>> pRows);\n')
    if j not in UNSUPPORTED:
        w(f'\t\t@PlsqlRoutine("CUR_ONE")\n\t\tList<{t}> curOneVc(int pNull);\n')
    w(f'\t\t@PlsqlRoutine("CUR_EMPTY")\n\t\tList<ObjVc{j}> curEmptyVc();')
    w("\t}\n")

ddl_types = ["CREATE TYPE rtx_t AS OBJECT (" + attrs + ")", "CREATE TYPE rtx_outer_t AS OBJECT (inner rtx_t)"]
for k, decl, *_ in COMPOSITE:
    ddl_types.append(f"CREATE TYPE rtx_{k}_list AS TABLE OF {decl}")
ddl_types.append("CREATE TYPE rtx_vc_arr AS VARRAY(3) OF VARCHAR2(40)")
ddl_types.append("CREATE TYPE rtx_holder_t AS OBJECT (items rtx_vc_list)")
drops = ["DROP PACKAGE rtx_pkg", "DROP TYPE rtx_holder_t FORCE", "DROP TYPE rtx_vc_arr FORCE",
         "DROP TYPE rtx_outer_t FORCE", "DROP TYPE rtx_t FORCE"] + [f"DROP TYPE rtx_{k}_list FORCE" for k, *_ in COMPOSITE]
w("\tprivate static final String[] DROPS = { " + ", ".join(f'"{d}"' for d in drops) + " };\n")
w("\t@BeforeAll\n\tstatic void create() {\n\t\tddl(DROPS);")
w("\t\tddl(" + ",\n\t\t\t\t".join(f'"{jstr(d)}"' for d in ddl_types) + ");")
w('\t\tddl("CREATE PACKAGE rtx_pkg AS"\n' + chunks(spec, "\t\t\t\t") + '\n\t\t\t\t+ " END;",')
w('\t\t\t\t"CREATE PACKAGE BODY rtx_pkg AS"\n' + chunks(body, "\t\t\t\t") + '\n\t\t\t\t+ " END;");')
w("\t\trequireCompiled();\n\t}\n")
w("""	@AfterAll
	static void drop() {
		ONE.close();
		ddl(DROPS);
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

	private static void requireCompiled() {
		try (Connection c = DATA_SOURCE.getConnection(); Statement s = c.createStatement();
				java.sql.ResultSet rs = s.executeQuery("select name || ' ' || line || ': ' || text from user_errors"
						+ " where name like 'RTX%' order by name, sequence")) {
			StringBuilder errors = new StringBuilder();
			while (rs.next()) {
				errors.append('\\n').append(rs.getString(1));
			}
			if (errors.length() > 0) {
				throw new IllegalStateException("the fixture did not compile:" + errors);
			}
		} catch (SQLException e) {
			throw new IllegalStateException(e);
		}
	}

	/** One session, so that RTX_PKG.CALLS counts the calls of the proxies made on it. */
	private static final com.zaxxer.hikari.HikariDataSource ONE = onePool();

	private static com.zaxxer.hikari.HikariDataSource onePool() {
		com.zaxxer.hikari.HikariDataSource pool = newPool();
		pool.setMaximumPoolSize(1);
		return pool;
	}

	/** How many times the fixture's routines ran, in this session: none, for a call refused before it. */
	private static int calls() throws SQLException {
		try (Connection c = ONE.getConnection(); CallableStatement call = c.prepareCall("begin ? := rtx_pkg.calls; end;")) {
			call.registerOutParameter(1, java.sql.Types.INTEGER);
			call.execute();
			return call.getInt(1);
		}
	}

	/** {@code method} of {@code proxy}, called with {@code nullValue} as the case: what it returns, or what it throws. */
	private static Object call(Object proxy, Method method, boolean nullValue) throws Throwable {
		Object[] args = new Object[method.getParameterCount()];
		Class<?>[] types = method.getParameterTypes();
		for (int i = 0; i < args.length; i++) {
			args[i] = types[i] == int.class ? (nullValue ? 1 : 0) : new PlsqlOut<>();
		}
		try {
			return method.invoke(proxy, args);
		} catch (InvocationTargetException e) {
			throw e.getCause();
		}
	}

	/** The Oracle text type a method reads, by its name's ending: retVc, listCl, outNch. */
	private static String[] sourceOf(String method) {
		for (String[] source : new String[][] { { "Nvc", "an NVARCHAR2" }, { "Ncl", "an NCLOB" }, { "Nch", "an NCHAR" },
				{ "Vc", "a VARCHAR2" }, { "Ch", "a CHAR" }, { "Cl", "a CLOB" } }) {
			if (method.endsWith(source[0])) {
				return source;
			}
		}
		throw new IllegalArgumentException(method);
	}

	private static List<Method> methodsOf(Class<?> type) {
		List<Method> methods = new ArrayList<>(List.of(type.getDeclaredMethods()));
		methods.sort(java.util.Comparator.comparing(Method::getName));
		return methods;
	}

	/**
	 * Each method of {@code type}, called with NULL and with an ISO 8601 text, is refused with a message that names
	 * the Oracle text type and the Java type; and, when {@code beforeTheCall}, before the routine runs.
	 */
	private static void everyMethodRefused(Class<?> type, String javaType, boolean beforeTheCall) throws SQLException {
		SoftAssertions softly = new SoftAssertions();
		{
			for (Method method : methodsOf(type)) {
				String[] source = sourceOf(method.getName());
				for (boolean nullValue : new boolean[] { true, false }) {
					Object proxy = PlsqlPackages.create(type, ONE);
					int before = calls();
					String outcome;
					try {
						outcome = "read " + call(proxy, method, nullValue);
					} catch (PlsqlMappingException e) {
						outcome = e.getMessage();
					} catch (Throwable e) {
						outcome = "! " + e;
					}
					String cell = type.getSimpleName() + "." + method.getName() + (nullValue ? " with NULL" : " with a text");
					softly.assertThat(outcome).as(cell).contains("is " + source[1] + ",").contains(javaType)
							.contains("@PlsqlConvert");
					if (beforeTheCall) {
						softly.assertThat(calls()).as(cell + ": the routine did not run").isEqualTo(before);
					}
				}
			}
		}
		softly.assertAll();
	}
""")
for j, t in JAVA:
    simple = t.rsplit(".", 1)[1]
    w(f"""	@Test
	@DisplayName("a text read into a {t}: refused before the call, whatever the text, every path")
	void text_into_{j}() throws SQLException {{
		everyMethodRefused({j}Reads.class, "{simple}", true);
	}}

	@Test
	@DisplayName("a text column of a cursor read into a {t}: refused as the cursor opens, by its type, empty or not")
	void cursor_text_into_{j}() throws SQLException {{
		everyMethodRefused({j}Cursors.class, "{simple}", false);
	}}

	@Test
	@DisplayName("validate() refuses every method that reads a text into a {t}, before any call")
	void validate_{j}() {{
		Object proxy = PlsqlPackages.create({j}Reads.class, DATA_SOURCE);
		String message = "";
		try {{
			PlsqlPackages.validate(proxy);
		}} catch (PlsqlMappingException e) {{
			message = e.getMessage();
		}}
		SoftAssertions softly = new SoftAssertions();
		for (Method method : methodsOf({j}Reads.class)) {{
			softly.assertThat(message).as(method.getName()).contains(method.getName() + "(");
		}}
		softly.assertAll();
	}}
""")
w("}\n")
open("penitent-core/src/test/java/io/github/rponte/penitent/integration/ReadsTextAsDateTest.java", "w").write("\n".join(L))
