package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlType;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A block's scalar that declares its Oracle type (#602), with {@code @PlsqlType} on a parameter or a scalar
 * {@code resultType}: checked as a routine's parameter of that base type is, PL/SQL's 32,767 bytes, a fraction into an
 * integer, a national text by its own count, and its declared length too, a text's or a {@code RAW}'s, as an
 * attribute's is (#431); registered and read by it, a {@code CLOB} as a {@code CLOB}. The Java type it is declared
 * with is checked against it, and a spelling that is not a type is refused, before the call. Without one, a block's
 * scalar goes as before, by its Java type.
 */
class BlockScalarTypeTest extends OracleIntegrationTest {

	interface Blocks {
		@PlsqlBlock("BEGIN :result := LENGTH(:t); END;")
		Long lengthOf(@PlsqlType("VARCHAR2(5)") String t);

		@PlsqlBlock("BEGIN :result := LENGTH(:t); END;")
		Long charsOf(@PlsqlType("VARCHAR2(3 CHAR)") String t);

		@PlsqlBlock("BEGIN :result := LENGTH(:t); END;")
		Long bytesOf(@PlsqlType("VARCHAR2(3 BYTE)") String t);

		@PlsqlBlock("BEGIN :result := LENGTH(:t); END;")
		Long nationalOf(@PlsqlType("NVARCHAR2(2)") String t);

		@PlsqlBlock("BEGIN :result := LENGTH(:t); END;")
		Long textOf(@PlsqlType("VARCHAR2") String t);

		@PlsqlBlock("DECLARE c CLOB := :t; BEGIN :result := DBMS_LOB.GETLENGTH(c); END;")
		Long clobOf(@PlsqlType("CLOB") String t);

		@PlsqlBlock("BEGIN :result := UTL_RAW.LENGTH(:r); END;")
		Long rawOf(@PlsqlType("RAW(2)") byte[] r);

		@PlsqlBlock("DECLARE n PLS_INTEGER := :n; BEGIN :result := n; END;")
		Long integerOf(@PlsqlType("PLS_INTEGER") BigDecimal n);

		@PlsqlBlock(value = "DECLARE c CLOB; BEGIN FOR i IN 1 .. 4 LOOP c := c || RPAD('a', 10000, 'a'); END LOOP;"
				+ " :result := c; END;", resultType = "CLOB")
		String bigClob();

		@PlsqlBlock("DECLARE v VARCHAR2(3) := 'b'; BEGIN :t := v; END;")
		void appended(@PlsqlType("VARCHAR2(3)") PlsqlOut<String> t);
	}

	/** What PL/SQL itself takes, measured, as the spelling's limits say: the widest text; SQL's NUMBER(*,s) it does not. */
	interface Limits {
		@PlsqlBlock("DECLARE v VARCHAR2(32767) := :t; BEGIN :result := LENGTH(v); END;")
		Long widest(@PlsqlType("VARCHAR2(32767)") String t);

		@PlsqlBlock("BEGIN :result := TO_CHAR(:n); END;")
		String anyPrecision(@PlsqlType("NUMBER(*,2)") BigDecimal n);

		@PlsqlBlock("BEGIN :result := LENGTH(:t); END;")
		Long tooWide(@PlsqlType("VARCHAR2(32768)") String t);
	}

	interface WrongJava {
		@PlsqlBlock("BEGIN :result := :d; END;")
		Long dateAsInteger(@PlsqlType("DATE") Integer d);
	}

	interface WrongSpelling {
		@PlsqlBlock("BEGIN :result := LENGTH(:t); END;")
		Long lengthOf(@PlsqlType("VARCHAR2(abc)") String t);
	}

	interface Unknown {
		@PlsqlBlock("BEGIN :result := LENGTH(:t); END;")
		Long typo(@PlsqlType("VARCHAR3(10)") String t);

		@PlsqlBlock("BEGIN :result := LENGTH(:t); END;")
		Long noSuchName(@PlsqlType("VARCHAR3") String t);

		@PlsqlBlock(value = "BEGIN :result := 'a'; END;", resultType = "VARCHAR3")
		String noSuchResult();

		@PlsqlBlock("BEGIN :result := LENGTH(:v); END;")
		Long vector(@PlsqlType("VECTOR") String v);
	}

	interface Booleans {
		@PlsqlBlock("BEGIN :result := CASE WHEN :b THEN 'T' WHEN NOT :b THEN 'F' ELSE 'N' END; END;")
		String declared(@PlsqlType("BOOLEAN") Boolean b);

		@PlsqlBlock("BEGIN :result := CASE WHEN :b THEN 'T' WHEN NOT :b THEN 'F' ELSE 'N' END; END;")
		String undeclared(Boolean b);
	}

	interface Documents {
		@PlsqlBlock("BEGIN :result := JSON_VALUE(:doc, '$.sku'); END;")
		String declared(@PlsqlType("JSON") io.github.rponte.penitent.json.PlsqlJson doc);

		@PlsqlBlock("BEGIN :result := JSON_VALUE(:doc, '$.sku'); END;")
		String undeclared(io.github.rponte.penitent.json.PlsqlJson doc);
	}

	private static String databaseCharset() throws java.sql.SQLException {
		try (java.sql.Connection connection = DATA_SOURCE.getConnection();
				java.sql.Statement statement = connection.createStatement();
				java.sql.ResultSet rows = statement.executeQuery("SELECT value FROM nls_database_parameters"
						+ " WHERE parameter = 'NLS_CHARACTERSET'")) {
			rows.next();
			return rows.getString(1);
		}
	}

	/** What a call gives: its value, or its exception's class and message, which a declared and an undeclared share. */
	private static String outcome(java.util.function.Supplier<Object> call) {
		try {
			return "value " + call.get();
		} catch (RuntimeException e) {
			return e.getClass().getSimpleName();
		}
	}

	@Test
	@DisplayName("the widest text and NUMBER(*,s), which PL/SQL declares, taken; a text wider than PL/SQL's, refused")
	void limits() throws java.sql.SQLException {
		Limits limits = PlsqlPackages.create(Limits.class, DATA_SOURCE);
		assertThat(limits.widest("a".repeat(32_767))).isEqualTo(32_767);
		assertThatThrownBy(() -> limits.anyPrecision(new BigDecimal("1.25"))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("NUMBER(*,2) is not an Oracle type as PL/SQL spells it");
		assertThatThrownBy(() -> limits.tooWide("a")).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining(":t of the block of Limits.tooWide: VARCHAR2(32768) is not an Oracle type as PL/SQL"
						+ " declares it: a length goes from 1 to 32,767");
		// PL/SQL refuses the same width, and SQL's NUMBER(*,s), itself, as the block is compiled
		try (java.sql.Connection connection = DATA_SOURCE.getConnection();
				java.sql.Statement statement = connection.createStatement()) {
			assertThatThrownBy(() -> statement.execute("DECLARE v VARCHAR2(32768); BEGIN NULL; END;"))
					.isInstanceOf(java.sql.SQLException.class).hasMessageContaining("PLS-00215");
			// PLS-00201 on 26ai, PLS-00103 before it, on 12.2, 19c and 21c, and on 11.2.0.4 EE ORA-06540 with
			// PLS-906, "Compilation is not possible" (#685), where 11.2.0.2 XE gives PLS-00103 (#680): a block that
			// does not compile, either way
			assertThatThrownBy(() -> statement.execute("DECLARE n NUMBER(*,2); BEGIN NULL; END;"))
					.isInstanceOf(java.sql.SQLException.class)
					.hasMessageMatching(DATABASE_MAJOR_VERSION < 12 ? "(?s).*(ORA-06540.*PLS-906|ORA-06550.*PLS-00103).*"
							: "(?s).*ORA-06550.*PLS-00(201|103).*");
		}
	}

	@Test
	@DisplayName("a name that is no scalar type nor one the dictionary has, said so, and a type Penitent does not carry")
	void unknown_names() {
		assertThatThrownBy(() -> PlsqlPackages.create(Unknown.class, DATA_SOURCE).typo("a"))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining(":t of the block of Unknown.typo")
				.hasMessageContaining("VARCHAR3(10) is no Oracle type");
		assertThatThrownBy(() -> PlsqlPackages.create(Unknown.class, DATA_SOURCE).noSuchName("a"))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("VARCHAR3")
				.hasMessageContaining("no scalar type as PL/SQL spells it");
		assertThatThrownBy(() -> PlsqlPackages.create(Unknown.class, DATA_SOURCE).noSuchResult())
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("VARCHAR3")
				.hasMessageContaining("no scalar type as PL/SQL spells it");
		assertThatThrownBy(() -> PlsqlPackages.create(Unknown.class, DATA_SOURCE).vector("[1]"))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining(":v of the block of Unknown.vector is declared as VECTOR, which Penitent does not"
						+ " carry");
	}

	@Test
	@DisplayName("a declared BOOLEAN goes as an undeclared Boolean does, on each version and driver")
	void declared_boolean() {
		Booleans booleans = PlsqlPackages.create(Booleans.class, DATA_SOURCE);
		for (Boolean b : new Boolean[] { true, false, null }) {
			assertThat(outcome(() -> booleans.declared(b))).as("BOOLEAN %s", b)
					.isEqualTo(outcome(() -> booleans.undeclared(b)));
		}
	}

	@Test
	@DisplayName("a declared JSON goes as an undeclared PlsqlJson does: from 21c, with driver 21; refused before the call before")
	void declared_json() {
		Documents documents = PlsqlPackages.create(Documents.class, DATA_SOURCE);
		io.github.rponte.penitent.json.PlsqlJson doc = io.github.rponte.penitent.json.PlsqlJson.of("{\"sku\":\"MOUSE-81\"}");
		String undeclared = outcome(() -> documents.undeclared(doc));
		assertThat(outcome(() -> documents.declared(doc))).isEqualTo(undeclared);
		boolean json = DATABASE_MAJOR_VERSION >= 21 && new oracle.jdbc.OracleDriver().getMajorVersion() >= 21;
		assertThat(undeclared).isEqualTo(json ? "value MOUSE-81" : "PlsqlMappingException");
	}

	interface Doubles {
		@PlsqlBlock("DECLARE d BINARY_DOUBLE := :d; BEGIN :result := TO_CHAR(d); END;")
		String undeclared(Double d);

		@PlsqlBlock("DECLARE d BINARY_DOUBLE := :d; BEGIN :result := TO_CHAR(d); END;")
		String declared(@PlsqlType("BINARY_DOUBLE") Double d);
	}

	private final Blocks blocks = PlsqlPackages.create(Blocks.class, DATA_SOURCE);

	private static final String BLOCK = " of the block of Blocks.";

	@Test
	@DisplayName("a text longer than VARCHAR2(5) declares is refused before the call, naming the placeholder")
	void declared_length() {
		assertThat(blocks.lengthOf("abcde")).isEqualTo(5);

		assertThatThrownBy(() -> blocks.lengthOf("abcdef")).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining(":t" + BLOCK + "lengthOf is a VARCHAR2(5 BYTE)");
	}

	@Test
	@DisplayName("CHAR semantics count characters, BYTE semantics the database's bytes, NVARCHAR2 UTF-16's")
	void length_semantics() throws java.sql.SQLException {
		assertThat(blocks.charsOf("ççç")).isEqualTo(3);
		assertThatThrownBy(() -> blocks.bytesOf("abcd")).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining(":t" + BLOCK + "bytesOf");
		// a ç is two bytes in AL32UTF8, and one in a single-byte set, as WE8DEC
		if (databaseCharset().equals("AL32UTF8")) {
			assertThatThrownBy(() -> blocks.bytesOf("ççç")).isInstanceOf(PlsqlMappingException.class)
					.hasMessageContaining(":t" + BLOCK + "bytesOf is a VARCHAR2(3 BYTE), and the value has 6 bytes");
		} else {
			assertThat(blocks.bytesOf("ççç")).isEqualTo(3);
		}
		assertThat(blocks.nationalOf("ab")).isEqualTo(2);
		assertThatThrownBy(() -> blocks.nationalOf("😀a")).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining(":t" + BLOCK + "nationalOf");
	}

	@Test
	@DisplayName("a VARCHAR2 is held to PL/SQL's 32,767 bytes, which a CLOB is not")
	void plsql_limit() {
		assertThatThrownBy(() -> blocks.textOf("a".repeat(40_000))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining(":t" + BLOCK + "textOf");
		assertThat(blocks.clobOf("a".repeat(40_000))).isEqualTo(40_000);
	}

	@Test
	@DisplayName("a RAW longer than RAW(2) declares is refused")
	void raw_length() {
		assertThat(blocks.rawOf(new byte[] { 1, 2 })).isEqualTo(2);
		assertThatThrownBy(() -> blocks.rawOf(new byte[] { 1, 2, 3 })).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining(":r" + BLOCK + "rawOf");
	}

	@Test
	@DisplayName("a fraction into a PLS_INTEGER is refused, which PL/SQL would round without an error")
	void integer_fraction() {
		assertThat(blocks.integerOf(new BigDecimal("2"))).isEqualTo(2);
		assertThatThrownBy(() -> blocks.integerOf(new BigDecimal("1.5"))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining(":n" + BLOCK + "integerOf");
	}

	@Test
	@DisplayName("resultType CLOB registers and reads a CLOB: 40,000 characters back as a String")
	void clob_result() {
		assertThat(blocks.bigClob()).hasSize(40_000);
	}

	@Test
	@DisplayName("an IN OUT is checked as it is sent, by its declared length")
	void in_out() {
		PlsqlOut<String> t = PlsqlOut.of("aa");
		blocks.appended(t);
		assertThat(t.get()).isEqualTo("b");

		assertThatThrownBy(() -> blocks.appended(PlsqlOut.of("aaaa"))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining(":t of the block of Blocks.appended");
	}

	@Test
	@DisplayName("a Java type the declared type does not take, and a spelling that is not a type, refused by validate")
	void refused_by_validate() {
		assertThatCode(() -> PlsqlPackages.validate(blocks)).doesNotThrowAnyException();
		assertThatThrownBy(() -> PlsqlPackages.validate(PlsqlPackages.create(WrongJava.class, DATA_SOURCE)))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining(":d of the block of WrongJava.dateAsInteger");
		assertThatThrownBy(() -> PlsqlPackages.validate(PlsqlPackages.create(WrongSpelling.class, DATA_SOURCE)))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("VARCHAR2(abc)");
	}

	@Test
	@DisplayName("a double beyond NUMBER's range: refused undeclared, saying how to declare it, taken as a BINARY_DOUBLE")
	void binary_double() {
		Doubles doubles = PlsqlPackages.create(Doubles.class, DATA_SOURCE);

		assertThatThrownBy(() -> doubles.undeclared(1e200)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("beyond the range of Oracle's NUMBER")
				.hasMessageContaining("@PlsqlType(\"BINARY_DOUBLE\")");
		assertThat(Double.parseDouble(doubles.declared(1e200))).isEqualTo(1e200);
	}
}
