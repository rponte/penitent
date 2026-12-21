package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlBoolean;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;

/**
 * A {@code Boolean} sent to a {@code CLOB} or an {@code NCLOB} {@code IN OUT} goes as its literal, as to an {@code IN}
 * and as a {@code String} to the same {@code IN OUT} (#511): it was bound as a {@code VARCHAR2} and registered as a LOB,
 * and the driver failed with {@code ORA-17012}. The routines give back what they got.
 */
class BooleanToLobInOutTest extends OracleIntegrationTest {

	@PlsqlPackage("FIXTURE_OBJECT_VALUES")
	interface Lobs {
		@PlsqlRoutine("INOUT_CLOB")
		void clob(PlsqlOut<Boolean> p);

		@PlsqlRoutine("INOUT_NCLOB")
		void nclob(PlsqlOut<Boolean> p);

		@PlsqlRoutine("INOUT_CLOB")
		void clobWords(@PlsqlBoolean(trueValue = "VERDADEIRO", falseValue = "FALSO") PlsqlOut<Boolean> p);

		@PlsqlRoutine("INOUT_NCLOB")
		void nclobWords(@PlsqlBoolean(trueValue = "VERDADEIRO", falseValue = "FALSO") PlsqlOut<Boolean> p);

		@PlsqlRoutine("INOUT_CLOB")
		void clobText(PlsqlOut<String> p);
	}

	private final Lobs lobs = PlsqlPackages.create(Lobs.class, DATA_SOURCE);

	@Test
	@DisplayName("a Boolean to a CLOB and an NCLOB IN OUT, by the type's literals, and back")
	void type_literals() {
		for (Boolean flag : new Boolean[] { true, false, null }) {
			PlsqlOut<Boolean> clob = PlsqlOut.of(flag);
			lobs.clob(clob);
			assertThat(clob.get()).isEqualTo(flag);

			PlsqlOut<Boolean> nclob = PlsqlOut.of(flag);
			lobs.nclob(nclob);
			assertThat(nclob.get()).isEqualTo(flag);
		}
	}

	@Test
	@DisplayName("a Boolean to a CLOB and an NCLOB IN OUT, by the literals of @PlsqlBoolean, and back")
	void declared_literals() {
		for (Boolean flag : new Boolean[] { true, false }) {
			PlsqlOut<Boolean> clob = PlsqlOut.of(flag);
			lobs.clobWords(clob);
			assertThat(clob.get()).isEqualTo(flag);

			PlsqlOut<Boolean> nclob = PlsqlOut.of(flag);
			lobs.nclobWords(nclob);
			assertThat(nclob.get()).isEqualTo(flag);
		}
	}

	@Test
	@DisplayName("as a String to the same IN OUT")
	void as_text_goes() {
		PlsqlOut<String> text = PlsqlOut.of("Y");
		lobs.clobText(text);
		assertThat(text.get()).isEqualTo("Y");
	}
}
