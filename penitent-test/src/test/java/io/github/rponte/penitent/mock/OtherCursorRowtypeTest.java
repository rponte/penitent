package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.doNothing;
import static io.github.rponte.penitent.mock.PlsqlMocks.eq;
import static io.github.rponte.penitent.mock.PlsqlMocks.out;
import static io.github.rponte.penitent.mock.PlsqlMocks.verify;
import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;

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
 * A cursor's {@code %ROWTYPE} of another package, {@code FREIGHT_CURSOR_ARGS.ITEM_NOTES}, returned, set as OUT and
 * matched by value by a stub (#382). Before 18c, as on Oracle 12.2, the dictionary does not name it, and the core finds
 * it among the cursors of the packages the spec depends on, its columns named as the argument's fields, as the mocks
 * name them too.
 */
class OtherCursorRowtypeTest {

	@PlsqlPackage("FREIGHT_OTHER_CURSOR_ARGS")
	interface CursorArgs {
		ItemNote rowOf(BigDecimal pId);

		void loadRow(BigDecimal pId, PlsqlOut<ItemNote> pRow);

		BigDecimal takesRow(ItemNote pRow);
	}

	/** FREIGHT_CURSOR_ARGS.ITEM_NOTES%ROWTYPE. */
	record ItemNote(Long id, String uf, String note) {
	}

	private static DataSource dataSource;

	private PlsqlMocks mocks;
	private CursorArgs args;

	@BeforeAll
	static void startDatabase() {
		dataSource = PlsqlMocks.wrap(TestDatabase.pool());
	}

	@BeforeEach
	void begin() {
		mocks = PlsqlMocks.on(dataSource);
		mocks.begin();
		args = PlsqlPackages.create(CursorArgs.class, dataSource);
	}

	@AfterEach
	void end() {
		mocks.end();
	}

	@Test
	@DisplayName("a stub returns one, a NULL column included, and sets one as OUT")
	void returned_and_out() {
		CursorArgs mock = mocks.mock(CursorArgs.class);
		if (legacy()) {
			// Oracle 11.2's dictionary does not tell a cursor's %ROWTYPE: the core refuses it (#687)
			assertThatThrownBy(() -> when(mock.rowOf(BigDecimal.ONE)).thenReturn(new ItemNote(1L, "SP", "first")))
					.isInstanceOf(io.github.rponte.penitent.exception.PlsqlMappingException.class)
					.hasMessageContaining("Oracle 11.2's dictionary says neither of which table, view or cursor");
			return;
		}
		when(mock.rowOf(BigDecimal.ONE)).thenReturn(new ItemNote(1L, "SP", "first"));
		when(mock.rowOf(BigDecimal.TEN)).thenReturn(new ItemNote(10L, null, null));
		doNothing().when(mock).loadRow(eq(new BigDecimal("2")), out(new ItemNote(2L, "CE", "out")));

		assertThat(args.rowOf(BigDecimal.ONE)).isEqualTo(new ItemNote(1L, "SP", "first"));
		assertThat(args.rowOf(BigDecimal.TEN)).isEqualTo(new ItemNote(10L, null, null));
		PlsqlOut<ItemNote> row = new PlsqlOut<>();
		args.loadRow(new BigDecimal("2"), row);
		assertThat(row.get()).isEqualTo(new ItemNote(2L, "CE", "out"));
	}

	@Test
	@DisplayName("a stub matches one by value, column by column, and verify counts it")
	void matched_by_value() {
		CursorArgs mock = mocks.mock(CursorArgs.class);
		if (legacy()) {
			// Oracle 11.2's dictionary does not tell a cursor's %ROWTYPE, a RECORD to the mocks, matched with any() (#687)
			assertThatThrownBy(() -> when(mock.takesRow(new ItemNote(1L, "SP", "n"))).thenReturn(BigDecimal.ONE))
					.hasMessageContaining("P_ROW is of PL/SQL RECORD, which the mocks match with any() only");
			return;
		}
		when(mock.takesRow(new ItemNote(1L, "SP", "n"))).thenReturn(BigDecimal.ONE);

		assertThat(args.takesRow(new ItemNote(1L, "SP", "n"))).isEqualByComparingTo("1");
		for (ItemNote other : new ItemNote[] { new ItemNote(1L, "SP", null), new ItemNote(1L, "CE", "n") }) {
			assertThatThrownBy(() -> args.takesRow(other)).isInstanceOfSatisfying(PlsqlRoutineRaisedException.class,
					e -> assertThat(e.getCode()).isEqualTo(20999));
		}
		verify(mock).takesRow(new ItemNote(1L, "SP", "n"));
	}

	/** Whether the database is Oracle 11.2, legacy, whose dictionary does not tell a cursor's %ROWTYPE (#687). */
	private static boolean legacy() {
		return TestDatabase.oracle().majorVersion() < 12;
	}
}
