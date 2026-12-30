package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A temporary LOB that a routine puts in a RECORD or a {@code %ROWTYPE} is freed by Oracle and the driver before it can
 * be read, {@code ORA-22922}, as plain JDBC shows, on every version and driver (#529): the read fails after the call,
 * naming the field and saying why and what to do, where it said only {@code ORA-22922: LOB value does not exist}. A
 * persistent LOB in the same RECORD is read. Making it work is #532.
 */
class RecordTemporaryLobTest extends OracleIntegrationTest {

	record Texts(String label, String c, String n) {
	}

	record Bytes(byte[] b) {
	}

	record Outer(Texts inner) {
	}

	record WithList(List<String> texts) {
	}

	record Doc(Long id, String body) {
	}

	@PlsqlPackage("FIXTURE_RECORD_LOB")
	interface RecordLob {
		int calls();

		Texts textsOf(String v);

		void giveTexts(String v, PlsqlOut<Texts> p);

		Bytes bytesOf();

		Outer outerOf(String v);

		WithList listOf(String v);

		Doc rowOf(String v);

		Texts persisted();
	}

	private final RecordLob records = pkg(RecordLob.class);

	/** The read fails after the routine ran, naming the field, the cause and what to do. */
	private void explained(Runnable call, String field) {
		int before = records.calls();
		assertThatThrownBy(call::run).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining(field)
				.hasMessageContaining("ORA-22922")
				.hasMessageContaining("a temporary LOB that the routine put in a RECORD")
				.hasMessageContaining("declare an OBJECT type")
				.hasMessageContaining("an OUT of its own");
		assertThat(records.calls()).isEqualTo(before + 1);
	}

	@Test
	@DisplayName("a RECORD's CLOB, NCLOB and BLOB field, returned and OUT: explained, naming the field")
	void fields() {
		assumePackageTypesBound();
		explained(() -> records.textsOf("hello"), "attribute C of");
		explained(() -> records.giveTexts("hello", new PlsqlOut<>()), "attribute C of");
		explained(() -> records.bytesOf(), "attribute B of");
	}

	@Test
	@DisplayName("a nested RECORD's field, a RECORD's collection of CLOB and a %ROWTYPE's CLOB column: explained")
	void nested_list_and_rowtype() {
		assumePackageTypesBound();
		explained(() -> records.outerOf("hello"), "attribute C of");
		explained(() -> records.listOf("hello"), "TEXTS");
		explained(() -> records.rowOf("hello"), "attribute BODY of");
	}

	@Test
	@DisplayName("a persistent LOB in a RECORD is read")
	void persistent_lob() {
		assertThat(records.persisted()).isEqualTo(new Texts("kept", "persisted", null));
	}
}
