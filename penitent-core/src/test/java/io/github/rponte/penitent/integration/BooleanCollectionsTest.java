package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlBoolean;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.PlsqlType;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import oracle.jdbc.OracleDriver;

/**
 * A collection of flags, sent and read, by its element's type: a package {@code TABLE OF BOOLEAN}, whose elements were
 * sent as the text {@code Y} or {@code N} and refused; a {@code TABLE OF NUMBER} with {@code 1} and {@code 0}; a
 * {@code TABLE OF VARCHAR2} with {@code Y} and {@code N}, or the declared literals. {@code null} stays {@code NULL}.
 * Drivers 19 and 21 send each element of a collection of {@code BOOLEAN} that is not null as {@code TRUE}, whatever
 * the Java value: the send is refused with them.
 */
class BooleanCollectionsTest extends OracleIntegrationTest {

	public record Holder(Long id, List<Boolean> flags) {
	}

	/** Its elements' NULL read as false, as a collection's that a routine returns is (#623). */
	public record NullFalseHolder(Long id, @PlsqlBoolean(nullAs = PlsqlBoolean.NullAs.FALSE) List<Boolean> flags) {
	}

	@PlsqlPackage("BCT_PKG")
	interface Flags {
		@PlsqlRoutine("BOOLS_SENT") String boolsSent(List<Boolean> flags);
		@PlsqlRoutine("BOOLS_OF") List<Boolean> boolsOf();
		/** Literals declared for a BOOLEAN's elements, which have none: the BOOLEAN's own, as for a scalar (#556). */
		@PlsqlRoutine("BOOLS_OF") @PlsqlBoolean(trueValue = "S", falseValue = "N", nullAs = PlsqlBoolean.NullAs.FALSE)
		List<Boolean> boolsOfSn();
		@PlsqlRoutine("BOOLS_SENT") String boolsSentSn(@PlsqlBoolean(trueValue = "S", falseValue = "N") List<Boolean> flags);
		@PlsqlRoutine("NUMS_SENT") String numsSent(List<Boolean> flags);
		@PlsqlRoutine("NUMS_OF") List<Boolean> numsOf();
		@PlsqlRoutine("TEXTS_SENT") String textsSent(List<Boolean> flags);
		@PlsqlRoutine("TEXTS_SENT") String textsSentSn(@PlsqlBoolean(trueValue = "S", falseValue = "N") List<Boolean> flags);
		@PlsqlRoutine("TEXTS_OF") @PlsqlBoolean(trueValue = "S", falseValue = "N") List<Boolean> textsOfSn();
		@PlsqlRoutine("REC_SENT") String recordSent(Holder holder);
		@PlsqlRoutine("REC_OF") Holder recordOf();
		@PlsqlRoutine("OBJ_SENT") String objectSent(Holder holder);
		@PlsqlRoutine("OBJ_OF") Holder objectOf();
		@PlsqlRoutine("NUMS_OF") @PlsqlBoolean(nullAs = PlsqlBoolean.NullAs.FALSE) List<Boolean> numsOfNullFalse();
		@PlsqlRoutine("REC_OF") NullFalseHolder recordOfNullFalse();
		@PlsqlRoutine("OBJ_OF") NullFalseHolder objectOfNullFalse();
	}

	/** Only reads collections of BOOLEAN: right with every driver, so never refused. */
	@PlsqlPackage("BCT_PKG")
	interface Reads {
		@PlsqlRoutine("BOOLS_OF") List<Boolean> boolsOf();
		@PlsqlRoutine("REC_OF") Holder recordOf();
	}

	/** A block that sends a TABLE OF BOOLEAN, which it names: refused as a routine's is, with drivers 19 and 21 (#552). */
	interface Blocks {
		@PlsqlBlock("begin :result := bct_pkg.bools_sent(:flags); end;")
		String boolsSent(@PlsqlType("BCT_PKG.BOOLS") List<Boolean> flags);
	}

	@PlsqlPackage("BCT_PKG")
	interface SendsList {
		@PlsqlRoutine("BOOLS_SENT") String boolsSent(List<Boolean> flags);
	}

	@PlsqlPackage("BCT_PKG")
	interface SendsRecord {
		@PlsqlRoutine("REC_SENT") String recordSent(Holder holder);
	}

	private final Flags flags = pkg(Flags.class);

	@BeforeAll
	static void create() throws SQLException {
		execute("CREATE OR REPLACE TYPE bct_nums_t AS TABLE OF NUMBER(1)",
				"CREATE OR REPLACE TYPE bct_texts_t AS VARRAY(5) OF VARCHAR2(1)",
				"CREATE OR REPLACE TYPE bct_holder_t AS OBJECT (id NUMBER, flags bct_nums_t)",
				"CREATE OR REPLACE PACKAGE bct_pkg AS TYPE bools IS TABLE OF BOOLEAN;"
						+ " FUNCTION bools_sent(l bools) RETURN VARCHAR2; FUNCTION bools_of RETURN bools;"
						+ " FUNCTION nums_sent(l bct_nums_t) RETURN VARCHAR2; FUNCTION nums_of RETURN bct_nums_t;"
						+ " FUNCTION texts_sent(l bct_texts_t) RETURN VARCHAR2; FUNCTION texts_of RETURN bct_texts_t;"
						+ " TYPE holder IS RECORD (id NUMBER, flags bools);"
						+ " FUNCTION rec_sent(h holder) RETURN VARCHAR2; FUNCTION rec_of RETURN holder;"
						+ " FUNCTION obj_sent(h bct_holder_t) RETURN VARCHAR2; FUNCTION obj_of RETURN bct_holder_t; END;",
				"CREATE OR REPLACE PACKAGE BODY bct_pkg AS"
						+ " FUNCTION d(x BOOLEAN) RETURN VARCHAR2 IS BEGIN"
						+ " RETURN CASE WHEN x THEN 'TRUE' WHEN NOT x THEN 'FALSE' ELSE 'NULL' END; END;"
						+ " FUNCTION bools_sent(l bools) RETURN VARCHAR2 IS BEGIN"
						+ " RETURN d(l(1)) || ',' || d(l(2)) || ',' || d(l(3)); END;"
						+ " FUNCTION bools_of RETURN bools IS BEGIN RETURN bools(TRUE, NULL, FALSE); END;"
						+ " FUNCTION nums_sent(l bct_nums_t) RETURN VARCHAR2 IS BEGIN"
						+ " RETURN NVL(TO_CHAR(l(1)), 'NULL') || ',' || NVL(TO_CHAR(l(2)), 'NULL') || ',' || NVL(TO_CHAR(l(3)), 'NULL'); END;"
						+ " FUNCTION nums_of RETURN bct_nums_t IS BEGIN RETURN bct_nums_t(1, NULL, 0); END;"
						+ " FUNCTION texts_sent(l bct_texts_t) RETURN VARCHAR2 IS BEGIN"
						+ " RETURN NVL(l(1), 'NULL') || ',' || NVL(l(2), 'NULL') || ',' || NVL(l(3), 'NULL'); END;"
						+ " FUNCTION texts_of RETURN bct_texts_t IS BEGIN RETURN bct_texts_t('s', NULL, 'n'); END;"
						+ " FUNCTION rec_sent(h holder) RETURN VARCHAR2 IS BEGIN"
						+ " RETURN d(h.flags(1)) || ',' || d(h.flags(2)) || ',' || d(h.flags(3)); END;"
						+ " FUNCTION rec_of RETURN holder IS h holder; BEGIN h.id := 1; h.flags := bools(TRUE, NULL, FALSE);"
						+ " RETURN h; END;"
						+ " FUNCTION obj_sent(h bct_holder_t) RETURN VARCHAR2 IS BEGIN RETURN NVL(TO_CHAR(h.flags(1)), 'NULL')"
						+ " || ',' || NVL(TO_CHAR(h.flags(2)), 'NULL') || ',' || NVL(TO_CHAR(h.flags(3)), 'NULL'); END;"
						+ " FUNCTION obj_of RETURN bct_holder_t IS BEGIN RETURN bct_holder_t(1, bct_nums_t(1, NULL, 0)); END; END;");
	}

	@AfterAll
	static void drop() throws SQLException {
		execute("DROP PACKAGE bct_pkg", "DROP TYPE bct_holder_t", "DROP TYPE bct_nums_t", "DROP TYPE bct_texts_t");
	}

	private static void execute(String... statements) throws SQLException {
		try (Connection c = DATA_SOURCE.getConnection(); Statement s = c.createStatement()) {
			for (String sql : statements) {
				s.execute(sql);
			}
		}
	}

	/**
	 * Whether a package's collection of BOOLEAN is sent right: drivers 19 and 21 send every element that is not null as
	 * TRUE, but on Oracle 11.2 a package's collection goes through lists of numbers, with every driver (#452, #733).
	 */
	private static boolean sendsBooleanElements() {
		return new OracleDriver().getMajorVersion() >= 23 || !packageTypesBound();
	}

	@Test
	@DisplayName("a package TABLE OF BOOLEAN read, NULL included, with every driver")
	void table_of_boolean_read() {
		assertThat(flags.boolsOf()).containsExactly(true, null, false);
		assertThat(flags.recordOf()).isEqualTo(new Holder(1L, Arrays.asList(true, null, false)));
	}

	@Test
	@DisplayName("a package TABLE OF BOOLEAN with literals declared: read as a BOOLEAN's, nullAs applied, as a scalar's")
	void table_of_boolean_read_with_literals() {
		assertThat(flags.boolsOfSn()).containsExactly(true, false, false);
	}

	@Test
	@DisplayName("a package TABLE OF BOOLEAN with literals declared, sent with driver 23, or on 11.2: as a BOOLEAN's")
	void table_of_boolean_sent_with_literals() {
		assumeTrue(sendsBooleanElements(), "drivers before 23 send every element as TRUE, from 12c on");
		assertThat(flags.boolsSentSn(Arrays.asList(true, null, false))).isEqualTo("TRUE,NULL,FALSE");
	}

	@Test
	@DisplayName("a package TABLE OF BOOLEAN sent, a parameter and a RECORD's field, with driver 23, or on 11.2 with any")
	void table_of_boolean_sent() {
		assumeTrue(sendsBooleanElements(), "drivers before 23 send every element as TRUE, from 12c on");
		assertThat(flags.boolsSent(Arrays.asList(true, null, false))).isEqualTo("TRUE,NULL,FALSE");
		assertThat(flags.recordSent(new Holder(1L, Arrays.asList(true, null, false)))).isEqualTo("TRUE,NULL,FALSE");
	}

	@Test
	@DisplayName("a package TABLE OF BOOLEAN sent with drivers 19 and 21: refused, rather than every false sent as TRUE")
	void table_of_boolean_refused_before_driver_23() {
		assumeFalse(sendsBooleanElements(), "driver 23 sends the elements right, and 11.2 sends them as numbers");
		assertThatThrownBy(() -> flags.boolsSent(Arrays.asList(true, false))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("PENITENT_IT_CORE.BCT_PKG.BOOLS is a collection of BOOLEAN, and driver "
						+ new OracleDriver().getMajorVersion() + " sends each of its elements that is not null as TRUE")
				.hasMessageContaining("SYS.ODCINUMBERLIST");
		assertThatThrownBy(() -> flags.recordSent(new Holder(1L, Arrays.asList(true, false))))
				.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("is a collection of BOOLEAN, and driver");
	}

	@Test
	@DisplayName("a block's TABLE OF BOOLEAN: sent with driver 23; refused by validate and before the call with 19 and 21")
	void block_table_of_boolean() {
		assumePackageTypesBound();
		Blocks blocks = pkg(Blocks.class);
		if (sendsBooleanElements()) {
			PlsqlPackages.validate(blocks);
			assertThat(blocks.boolsSent(Arrays.asList(true, null, false))).isEqualTo("TRUE,NULL,FALSE");
			return;
		}
		String refusal = "is a collection of BOOLEAN, and driver " + new OracleDriver().getMajorVersion()
				+ " sends each of its elements that is not null as TRUE";
		assertThatThrownBy(() -> PlsqlPackages.validate(blocks)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining(refusal);
		assertThatThrownBy(() -> blocks.boolsSent(Arrays.asList(true, false))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining(refusal);
	}

	@Test
	@DisplayName("validate refuses sending a TABLE OF BOOLEAN with drivers 19 and 21, a parameter and a RECORD's field,"
			+ " naming the ways around it; reading one passes")
	void validate_with_drivers_before_23() {
		PlsqlPackages.validate(pkg(Reads.class));
		if (sendsBooleanElements()) {
			PlsqlPackages.validate(pkg(SendsList.class));
			PlsqlPackages.validate(pkg(SendsRecord.class));
			return;
		}
		int driver = new OracleDriver().getMajorVersion();
		assertThatThrownBy(() -> PlsqlPackages.validate(pkg(SendsList.class))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("L of PENITENT_IT_CORE.BCT_PKG.BOOLS_SENT: PENITENT_IT_CORE.BCT_PKG.BOOLS is a collection of"
						+ " BOOLEAN, and driver " + driver + " sends each of its elements that is not null as TRUE, whatever"
						+ " the Java value. Send it with driver 23 or later; or, with any driver, as numbers: through a"
						+ " routine that takes a collection of NUMBER, as SYS.ODCINUMBERLIST, and builds the collection of"
						+ " BOOLEAN in PL/SQL, or through a @PlsqlBlock that does the same. Reading it is right with every"
						+ " driver");
		assertThatThrownBy(() -> PlsqlPackages.validate(pkg(SendsRecord.class))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("FLAGS of PENITENT_IT_CORE.BCT_PKG.HOLDER: PENITENT_IT_CORE.BCT_PKG.BOOLS is a collection of"
						+ " BOOLEAN, and driver " + driver);
	}

	@Test
	@DisplayName("an OBJECT's TABLE OF NUMBER attribute of flags: 1 and 0, sent and read")
	void number_collection_attribute() {
		assertThat(flags.objectSent(new Holder(1L, Arrays.asList(true, null, false)))).isEqualTo("1,NULL,0");
		assertThat(flags.objectOf()).isEqualTo(new Holder(1L, Arrays.asList(true, null, false)));
	}

	@Test
	@DisplayName("a TABLE OF NUMBER of flags: 1 and 0, sent and read")
	void table_of_number() {
		assertThat(flags.numsSent(Arrays.asList(true, null, false))).isEqualTo("1,NULL,0");
		assertThat(flags.numsOf()).containsExactly(true, null, false);
	}

	@Test
	@DisplayName("a VARRAY OF VARCHAR2 of flags: Y and N, or the declared literals, read ignoring case")
	void varray_of_text() {
		assertThat(flags.textsSent(Arrays.asList(true, null, false))).isEqualTo("Y,NULL,N");
		assertThat(flags.textsSentSn(Arrays.asList(true, null, false))).isEqualTo("S,NULL,N");
		assertThat(flags.textsOfSn()).containsExactly(true, null, false);
	}

	@Test
	@DisplayName("a collection attribute's NULL element read through its nullAs, as a returned collection's is: a RECORD's"
			+ " TABLE OF BOOLEAN and an OBJECT's TABLE OF NUMBER (#623)")
	void null_element_of_an_attribute_read_through_null_as() {
		assertThat(flags.boolsOfSn()).containsExactly(true, false, false);
		assertThat(flags.numsOfNullFalse()).containsExactly(true, false, false);

		assertThat(flags.recordOfNullFalse()).isEqualTo(new NullFalseHolder(1L, Arrays.asList(true, false, false)));
		assertThat(flags.objectOfNullFalse()).isEqualTo(new NullFalseHolder(1L, Arrays.asList(true, false, false)));
	}
}
