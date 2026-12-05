package io.github.rponte.penitent.mock.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A stub whose value is too large for Oracle to compile (#130): the error as Oracle 26ai left it in
 * {@code ALL_ERRORS} for a collection of 20,000 object types, as 23ai did (#69). The limit itself depends on the
 * instance's {@code PGA_AGGREGATE_LIMIT}, so no test reaches it.
 */
class TooLargeStubTest {

	private static final String PGA = "0: ORA-04036: PGA memory used by the instance or PDB exceeds PGA_AGGREGATE_LIMIT.";

	@Test
	@DisplayName("the PGA limit, met compiling the body, says that the stubs are too large and what to do, without the"
			+ " body")
	void pga_limit() {
		String message = MockSession.tooLarge("SHOP.ORDERS", List.of(PGA));

		assertThat(message)
				.isEqualTo("the stubs of SHOP.ORDERS, with the one just made, are too large for Oracle to compile:"
						+ " compiling the mocked body went beyond the memory the instance allows, ORA-04036: PGA memory"
						+ " used by the instance or PDB exceeds PGA_AGGREGATE_LIMIT. Stub a smaller value, as a"
						+ " collection of fewer elements, or replace the routine with a script, @PlsqlMockScript, whose"
						+ " PL/SQL builds the value. The body is not shown: it holds the values written out");
	}

	@Test
	@DisplayName("any other error is not about size")
	void other_errors() {
		assertThat(MockSession.tooLarge("SHOP.ORDERS",
				List.of("12/5: PLS-00302: component 'NOPE' must be declared"))).isNull();
		assertThat(MockSession.tooLarge("SHOP.ORDERS", List.of())).isNull();
	}
}
