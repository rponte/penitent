package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.doNothing;
import static io.github.rponte.penitent.mock.PlsqlMocks.eq;
import static io.github.rponte.penitent.mock.PlsqlMocks.out;
import static io.github.rponte.penitent.mock.PlsqlMocks.verify;
import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.exception.PlsqlRoutineRaisedException;

/**
 * A cursor's {@code %ROWTYPE} beside a cursor of the same bare types and another scale and fraction, read first
 * (#429). Before 18c, as on Oracle 12.2, the core binds it as the cursor whose types are its exactly: a stub's
 * {@code NUMBER(10,2)} and {@code TIMESTAMP(6)} come back whole, and a stub matches it by its exact value.
 */
class ExactRowtypeTest {

	@PlsqlPackage("FREIGHT_EXACT_ARGS")
	interface ExactArgs {
		Amount rowOf(BigDecimal pId);

		void loadRow(BigDecimal pId, PlsqlOut<Amount> pRow);

		BigDecimal takesRow(Amount pRow);
	}

	/** FREIGHT_EXACT_ARGS.B_ROWS%ROWTYPE: a NUMBER(10,2) and a TIMESTAMP(6). */
	record Amount(BigDecimal amount, LocalDateTime placed) {
	}

	private static final LocalDateTime PLACED = LocalDateTime.parse("2026-01-02T03:04:05.123456");

	private static DataSource dataSource;

	private PlsqlMocks mocks;
	private ExactArgs args;

	@BeforeAll
	static void startDatabase() {
		dataSource = PlsqlMocks.wrap(TestDatabase.pool());
	}

	@BeforeEach
	void begin() {
		mocks = PlsqlMocks.on(dataSource);
		mocks.begin();
		args = PlsqlPackages.create(ExactArgs.class, dataSource);
	}

	@AfterEach
	void end() {
		mocks.end();
	}

	@Test
	@DisplayName("a stub returns one and sets one as OUT, its scale and fraction whole")
	void returned_and_out() {
		ExactArgs mock = mocks.mock(ExactArgs.class);
		if (legacy()) {
			// Oracle 11.2's dictionary does not tell a cursor's %ROWTYPE: the core refuses it (#687)
			assertThatThrownBy(() -> when(mock.rowOf(BigDecimal.ONE)).thenReturn(new Amount(new BigDecimal("1.55"), PLACED)))
					.isInstanceOf(io.github.rponte.penitent.exception.PlsqlMappingException.class)
					.hasMessageContaining("Oracle 11.2's dictionary says neither of which table, view or cursor");
			return;
		}
		when(mock.rowOf(BigDecimal.ONE)).thenReturn(new Amount(new BigDecimal("1.55"), PLACED));
		doNothing().when(mock).loadRow(eq(new BigDecimal("2")), out(new Amount(new BigDecimal("2.25"), PLACED)));

		Amount returned = args.rowOf(BigDecimal.ONE);
		assertThat(returned.amount()).isEqualByComparingTo("1.55");
		assertThat(returned.placed()).isEqualTo(PLACED);
		PlsqlOut<Amount> row = new PlsqlOut<>();
		args.loadRow(new BigDecimal("2"), row);
		assertThat(row.get().amount()).isEqualByComparingTo("2.25");
		assertThat(row.get().placed()).isEqualTo(PLACED);
	}

	@Test
	@DisplayName("a stub matches one by its exact value, and verify counts it")
	void matched_by_value() {
		ExactArgs mock = mocks.mock(ExactArgs.class);
		if (legacy()) {
			// Oracle 11.2's dictionary does not tell a cursor's %ROWTYPE, a RECORD to the mocks, matched with any() (#687)
			assertThatThrownBy(() -> when(mock.takesRow(new Amount(new BigDecimal("1.55"), PLACED))).thenReturn(BigDecimal.ONE))
					.hasMessageContaining("P_ROW is of PL/SQL RECORD, which the mocks match with any() only");
			return;
		}
		when(mock.takesRow(new Amount(new BigDecimal("1.55"), PLACED))).thenReturn(BigDecimal.ONE);

		assertThat(args.takesRow(new Amount(new BigDecimal("1.55"), PLACED))).isEqualByComparingTo("1");
		for (Amount other : new Amount[] { new Amount(new BigDecimal("1.56"), PLACED),
				new Amount(new BigDecimal("1.55"), PLACED.withNano(123_000_000)) }) {
			assertThatThrownBy(() -> args.takesRow(other)).isInstanceOfSatisfying(PlsqlRoutineRaisedException.class,
					e -> assertThat(e.getCode()).isEqualTo(20999));
		}
		verify(mock).takesRow(new Amount(new BigDecimal("1.55"), PLACED));
	}

	/** Whether the database is Oracle 11.2, legacy, whose dictionary does not tell a cursor's %ROWTYPE (#687). */
	private static boolean legacy() {
		return TestDatabase.oracle().majorVersion() < 12;
	}
}
