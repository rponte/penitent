package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.any;
import static io.github.rponte.penitent.mock.PlsqlMocks.doNothing;
import static io.github.rponte.penitent.mock.PlsqlMocks.out;
import static io.github.rponte.penitent.mock.PlsqlMocks.times;
import static io.github.rponte.penitent.mock.PlsqlMocks.verify;
import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.List;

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
 * A routine that hands back a cursor, as its return value or an {@code OUT}: a stub cannot write one yet (#63), so a
 * stub that gives it rows is refused, naming the routine and the parameter, before anything is compiled (#421). A stub
 * that leaves it {@code NULL}, which the core reads as an empty list, or raises an error, is taken.
 */
class StubCursorTest {

	@PlsqlPackage("FREIGHT_CURSORS")
	interface Cursors {
		List<Quote> quotes(String pUf);

		List<Quote> typedQuotes(String pUf);

		void findQuotes(String pUf, PlsqlOut<List<Quote>> pRows);
	}

	record Quote(BigDecimal value, String uf) {
	}

	private static final Quote SP = new Quote(BigDecimal.ONE, "SP");

	private static DataSource dataSource;

	private PlsqlMocks mocks;
	private Cursors cursors;

	@BeforeAll
	static void startDatabase() {
		dataSource = PlsqlMocks.wrap(TestDatabase.pool());
	}

	@BeforeEach
	void begin() {
		mocks = PlsqlMocks.on(dataSource);
		mocks.begin();
		cursors = PlsqlPackages.create(Cursors.class, dataSource);
	}

	@AfterEach
	void end() {
		mocks.end();
	}

	/** The routine's own rows, as it answers when no stub was kept. */
	private void real() {
		assertThat(cursors.quotes("CE")).containsExactly(new Quote(BigDecimal.TEN, "CE"));
		assertThat(cursors.typedQuotes("CE")).containsExactly(new Quote(BigDecimal.TEN, "CE"));
		PlsqlOut<List<Quote>> rows = new PlsqlOut<>();
		cursors.findQuotes("CE", rows);
		assertThat(rows.get()).containsExactly(new Quote(BigDecimal.TEN, "CE"));
	}

	@Test
	@DisplayName("rows returned, weak and strong cursors, a list empty or not: refused naming the routine and #63,"
			+ " the routine left as it was")
	void returned_refused() {
		Cursors mock = mocks.mock(Cursors.class);

		assertThatThrownBy(() -> when(mock.quotes(any())).thenReturn(List.of(SP)))
				.isInstanceOf(IllegalStateException.class)
				.hasMessage("PENITENT_IT_MOCKS.FREIGHT_CURSORS.QUOTES returns a cursor, which a stub cannot write"
						+ " yet (https://github.com/rponte/penitent/issues/63): leave it NULL, read as an empty list,"
						+ " with thenReturn(null), raise an error, or let the routine run over rows the test inserts");
		assertThatThrownBy(() -> when(mock.quotes(any())).thenReturn(List.of()))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageStartingWith("PENITENT_IT_MOCKS.FREIGHT_CURSORS.QUOTES returns a cursor");
		assertThatThrownBy(() -> when(mock.typedQuotes("SP")).thenReturn(List.of(SP)))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageStartingWith("PENITENT_IT_MOCKS.FREIGHT_CURSORS.TYPED_QUOTES returns a cursor");
		real();
	}

	@Test
	@DisplayName("rows set as an OUT with out(...), a list empty or not: refused naming the parameter and #63, the"
			+ " routine left as it was")
	void out_refused() {
		Cursors mock = mocks.mock(Cursors.class);

		assertThatThrownBy(() -> doNothing().when(mock).findQuotes(any(), out(List.of(SP))))
				.isInstanceOf(IllegalStateException.class)
				.hasMessage("PENITENT_IT_MOCKS.FREIGHT_CURSORS.FIND_QUOTES: P_ROWS is an OUT cursor, which a stub"
						+ " cannot write yet (https://github.com/rponte/penitent/issues/63): leave it NULL, read as an"
						+ " empty list, with any() or new PlsqlOut<>(), raise an error, or let the routine run over rows"
						+ " the test inserts");
		assertThatThrownBy(() -> doNothing().when(mock).findQuotes(any(), out(List.of())))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageStartingWith("PENITENT_IT_MOCKS.FREIGHT_CURSORS.FIND_QUOTES: P_ROWS is an OUT cursor");
		real();
	}

	@Test
	@DisplayName("a cursor left NULL by the stub, returned or as an OUT: read as an empty list, and verified")
	void left_null() {
		Cursors mock = mocks.mock(Cursors.class);
		when(mock.quotes(any())).thenReturn(null);
		when(mock.typedQuotes(any())).thenReturn(null);
		doNothing().when(mock).findQuotes(any(), any());

		assertThat(cursors.quotes("SP")).isEmpty();
		assertThat(cursors.typedQuotes("SP")).isEmpty();
		PlsqlOut<List<Quote>> rows = new PlsqlOut<>();
		cursors.findQuotes("SP", rows);
		assertThat(rows.get()).isEmpty();
		verify(mock).quotes("SP");
		verify(mock, times(1)).findQuotes(any(), any());
	}

	@Test
	@DisplayName("an error raised instead of the cursor")
	void raised() {
		Cursors mock = mocks.mock(Cursors.class);
		when(mock.quotes("SP")).thenThrow(-20421, "no quotes");
		PlsqlMocks.doThrow(-20422, "none found").when(mock).findQuotes(any(), any());

		assertThatThrownBy(() -> cursors.quotes("SP")).isInstanceOfSatisfying(PlsqlRoutineRaisedException.class,
				e -> assertThat(e.getCode()).isEqualTo(20421));
		assertThatThrownBy(() -> cursors.findQuotes("SP", new PlsqlOut<>()))
				.isInstanceOfSatisfying(PlsqlRoutineRaisedException.class, e -> assertThat(e.getCode()).isEqualTo(20422));
	}
}
