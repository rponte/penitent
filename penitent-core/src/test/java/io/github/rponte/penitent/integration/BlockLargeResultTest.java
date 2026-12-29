package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Blob;
import java.sql.Clob;
import java.sql.SQLException;

import javax.sql.rowset.serial.SerialBlob;
import javax.sql.rowset.serial.SerialClob;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlPackages;

/**
 * A block's {@code :result} above PL/SQL's 32,767 bytes (#135). A {@code String} needs {@code resultType = "CLOB"},
 * which {@link BlockScalarTypeTest} covers. A {@code java.sql.Clob} or a {@code java.sql.Blob} declares the LOB by
 * its Java type, so it comes back whole without {@code resultType}, and goes whole as a parameter without
 * {@code @PlsqlType}; a {@code byte[]} declares {@code BLOB} with
 * {@code resultType}, as a {@code String} declares {@code CLOB}.
 */
class BlockLargeResultTest extends OracleIntegrationTest {

	/** 40,000 characters or bytes, past the 32,767 a {@code VARCHAR2} or a {@code RAW} holds in PL/SQL. */
	private static final int LARGE = 40_000;

	interface Blocks {
		@PlsqlBlock("DECLARE c CLOB; BEGIN FOR i IN 1 .. 4 LOOP c := c || RPAD('a', 10000, 'a'); END LOOP;"
				+ " :result := c; END;")
		Clob clob();

		@PlsqlBlock("DECLARE b BLOB; BEGIN DBMS_LOB.CREATETEMPORARY(b, TRUE); FOR i IN 1 .. 4 LOOP"
				+ " DBMS_LOB.WRITEAPPEND(b, 10000, UTL_RAW.COPIES('AB', 10000)); END LOOP; :result := b; END;")
		Blob blob();

		@PlsqlBlock(value = "DECLARE b BLOB; BEGIN DBMS_LOB.CREATETEMPORARY(b, TRUE); FOR i IN 1 .. 4 LOOP"
				+ " DBMS_LOB.WRITEAPPEND(b, 10000, UTL_RAW.COPIES('AB', 10000)); END LOOP; :result := b; END;",
				resultType = "BLOB")
		byte[] bytes();

		@PlsqlBlock("DECLARE c CLOB := :c; BEGIN :result := DBMS_LOB.GETLENGTH(c); END;")
		long lengthOfClob(Clob c);

		@PlsqlBlock("DECLARE b BLOB := :b; BEGIN :result := DBMS_LOB.GETLENGTH(b); END;")
		long lengthOfBlob(Blob b);
	}

	private final Blocks blocks = PlsqlPackages.create(Blocks.class, DATA_SOURCE);

	@Test
	@DisplayName("a java.sql.Clob :result comes back whole past 32,767 characters, without resultType")
	void a_clob_result() throws SQLException {
		Clob clob = blocks.clob();

		assertThat(clob.length()).isEqualTo(LARGE);
		assertThat(clob.getSubString(1, (int) clob.length())).isEqualTo("a".repeat(LARGE));
	}

	@Test
	@DisplayName("a java.sql.Blob :result comes back whole past 32,767 bytes, without resultType")
	void a_blob_result() throws SQLException {
		Blob blob = blocks.blob();

		assertThat(blob.length()).isEqualTo(LARGE);
		assertThat(blob.getBytes(1, (int) blob.length())).containsOnly((byte) 0xAB);
	}

	@Test
	@DisplayName("a java.sql.Clob and a java.sql.Blob parameter go whole past 32,767, into a CLOB and a BLOB")
	void clob_and_blob_parameters() throws SQLException {
		assertThat(blocks.lengthOfClob(new SerialClob("a".repeat(LARGE).toCharArray()))).isEqualTo(LARGE);
		byte[] bytes = new byte[LARGE];
		java.util.Arrays.fill(bytes, (byte) 0xAB);
		assertThat(blocks.lengthOfBlob(new SerialBlob(bytes))).isEqualTo(LARGE);
	}

	@Test
	@DisplayName("a byte[] :result declared a BLOB with resultType comes back whole past 32,767 bytes")
	void a_byte_array_declared_blob() {
		byte[] bytes = blocks.bytes();

		assertThat(bytes).hasSize(LARGE).containsOnly((byte) 0xAB);
	}
}
