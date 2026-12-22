package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.exception.PlsqlRoutineRaisedException;

/**
 * A null sent to a parameter of a {@code NOT NULL} subtype, which Oracle refuses at the call with {@code ORA-06502}
 * alone (#438): the failure says that it came from the call, before the routine ran, and names the null arguments. The
 * dictionary gives only the base type, {@code NATURALN} as {@code BINARY_INTEGER}, so the call cannot be refused before.
 * An {@code ORA-06502} of the routine's body, or of a value it returns, stays as it is.
 */
class NotNullSubtypeTest extends OracleIntegrationTest {

	@PlsqlPackage("FIXTURE_NOT_NULL_SUBTYPE")
	interface NotNull {
		int calls();

		BigDecimal naturalnIn(Long p);

		BigDecimal positivenIn(Long p);

		BigDecimal simpleIn(Long p);

		BigDecimal amountIn(BigDecimal p);

		BigDecimal requiredIn(BigDecimal p);

		BigDecimal twoIn(Long pFirst, String pSecond);

		void naturalnInout(PlsqlOut<Long> p);

		void amountInout(PlsqlOut<BigDecimal> p);

		void naturalnOut(PlsqlOut<Long> p);

		BigDecimal nullAmount();

		BigDecimal bodyFails(BigDecimal p);
	}

	private final NotNull notNull = pkg(NotNull.class);

	/** Fails at the call, before the routine ran, saying so. */
	private String atTheCall(Runnable call) {
		int before = notNull.calls();
		Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(call::run);
		assertThat(thrown).isInstanceOf(PlsqlRoutineRaisedException.class);
		assertThat(((PlsqlRoutineRaisedException) thrown).getCode()).isEqualTo(6502);
		assertThat(thrown.getMessage()).contains("ORA-06502").contains("came from the call, before")
				.contains("FIXTURE_NOT_NULL_SUBTYPE.");
		assertThat(notNull.calls()).isEqualTo(before);
		return thrown.getMessage();
	}

	@Test
	@DisplayName("a null to an IN of NATURALN, POSITIVEN, SIMPLE_INTEGER, a SUBTYPE NOT NULL and a %TYPE of a NOT NULL"
			+ " variable: at the call, naming the null argument")
	void null_in() {
		assertThat(atTheCall(() -> notNull.naturalnIn(null))).contains("P was null").contains("NOT NULL subtype");
		assertThat(atTheCall(() -> notNull.positivenIn(null))).contains("P was null");
		assertThat(atTheCall(() -> notNull.simpleIn(null))).contains("P was null");
		assertThat(atTheCall(() -> notNull.amountIn(null))).contains("P was null");
		assertThat(atTheCall(() -> notNull.requiredIn(null))).contains("P was null");
		assertThat(atTheCall(() -> notNull.twoIn(null, null))).contains("P_FIRST and P_SECOND were null");
	}

	@Test
	@DisplayName("an IN OUT sent null, and an OUT: at the call, naming them")
	void null_in_out_and_out() {
		assertThat(atTheCall(() -> notNull.naturalnInout(new PlsqlOut<>()))).contains("P was null");
		assertThat(atTheCall(() -> notNull.amountInout(new PlsqlOut<>()))).contains("P was null");
		assertThat(atTheCall(() -> notNull.naturalnOut(new PlsqlOut<>()))).contains("P was an OUT");
	}

	@Test
	@DisplayName("no null argument: at the call, a value out of the subtype's range")
	void out_of_range() {
		assertThat(atTheCall(() -> notNull.positivenIn(0L))).contains("no argument was null")
				.contains("out of its parameter's subtype");
	}

	@Test
	@DisplayName("ORA-06502 in the routine's body, or of a NULL it returns: as it is, the routine ran")
	void in_the_routine() {
		int before = notNull.calls();
		assertThatThrownBy(() -> notNull.bodyFails(BigDecimal.TEN)).isInstanceOf(PlsqlRoutineRaisedException.class)
				.hasMessageContaining("ORA-06502").hasMessageNotContaining("came from the call");
		assertThatThrownBy(() -> notNull.nullAmount()).isInstanceOf(PlsqlRoutineRaisedException.class)
				.hasMessageContaining("ORA-06502").hasMessageNotContaining("came from the call");
		assertThat(notNull.calls()).isEqualTo(before + 2);
	}
}
