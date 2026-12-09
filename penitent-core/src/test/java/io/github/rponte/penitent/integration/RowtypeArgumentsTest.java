package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A {@code %ROWTYPE} where the dictionary names its table, and where it does not (#340, #351). Before 18c, as on
 * Oracle 12.2, {@code ALL_ARGUMENTS} leaves the type of a {@code %ROWTYPE} parameter or return value empty, and lists
 * its fields: the library binds it as the {@code %ROWTYPE} of a table the package depends on whose columns are those
 * fields, which makes the same call, so it works on every version; of two tables of the same columns, the first by
 * owner and name, which makes the same call too. A cursor's {@code %ROWTYPE} binds by the name
 * {@code PACKAGE.CURSOR%ROWTYPE} (#350): from 18c on, the dictionary names its package and cursor; before, the library
 * finds it by its shape among the package's own cursors, first. Without a cursor or a table of its shape, as for a
 * cursor of another package before 18c, the call and {@code validate} refuse it, saying what to declare instead. As a
 * collection's element, the dictionary names it on every version. A RECORD with a {@code %ROWTYPE} field is #349.
 */
class RowtypeArgumentsTest extends OracleIntegrationTest {

	record Item(Long id, String description, BigDecimal quantity, LocalDate registeredAt) {
	}

	record ItemId(Long id, String description) {
	}

	@PlsqlPackage("FIXTURE_ROWTYPE_ARGS")
	interface Named {
		List<Item> echoItems(List<Item> value);
	}

	@PlsqlPackage("FIXTURE_ROWTYPE_ARGS")
	interface Unnamed {
		Item echoItem(Item value);

		String descriptionOf(Item value);

		Item newItem(long id);

		void outItem(PlsqlOut<Item> value);

		void renamedItem(PlsqlOut<Item> value);
	}

	@PlsqlPackage("FIXTURE_ROWTYPE_ARGS")
	interface CursorRow {
		long idOf(ItemId value);

		ItemId echoItemId(ItemId value);

		ItemId newItemId(long id);

		void outItemId(PlsqlOut<ItemId> value);

		void renamedItemId(PlsqlOut<ItemId> value);
	}

	record Pair(Long code, String label) {
	}

	record Renamed(Long num, String text) {
	}

	/** A table's %ROWTYPE and a cursor's of the same types, whose columns are named otherwise. */
	@PlsqlPackage("FIXTURE_ROWTYPE_TWINS")
	interface Twins {
		long codeOf(Pair value);

		String textOf(Renamed value);
	}

	/** FIXTURE_ROWTYPE_PAIR's %ROWTYPE and FIXTURE_ROWTYPE_PAIR_COPY's, a table of the same columns. */
	@PlsqlPackage("FIXTURE_ROWTYPE_SAME")
	interface SameColumns {
		String labelOf(Pair value);

		Pair copied(Pair value);

		void relabel(PlsqlOut<Pair> value);
	}

	/** A cursor's %ROWTYPE of FIXTURE_ROWTYPE_ARGS, in another package. */
	@PlsqlPackage("FIXTURE_ROWTYPE_OTHER")
	interface OtherCursorRow {
		long idOf(ItemId value);
	}

	private static final Item ITEM = new Item(1L, "one", new BigDecimal("1.5"), LocalDate.parse("2018-01-15"));

	private final Named named = pkg(Named.class);
	private final Unnamed unnamed = pkg(Unnamed.class);
	private final CursorRow cursorRow = pkg(CursorRow.class);

	@Test
	@DisplayName("a collection of %ROWTYPE, on every version")
	void collection_on_every_version() {
		assertThat(named.echoItems(List.of(ITEM))).containsExactly(ITEM);
		PlsqlPackages.validate(named);
	}

	@Test
	@DisplayName("a %ROWTYPE parameter, return value, OUT and IN OUT, on every version")
	void arguments_on_every_version() {
		assertThat(unnamed.echoItem(ITEM)).isEqualTo(ITEM);
		assertThat(unnamed.descriptionOf(ITEM)).isEqualTo("one");
		assertThat(unnamed.newItem(3)).isEqualTo(new Item(3L, "new", null, null));
		PlsqlOut<Item> out = new PlsqlOut<>();
		unnamed.outItem(out);
		assertThat(out.get()).isEqualTo(new Item(7L, "out", null, null));
		PlsqlOut<Item> renamed = PlsqlOut.of(ITEM);
		unnamed.renamedItem(renamed);
		assertThat(renamed.get().description()).isEqualTo("renamed one");
		PlsqlPackages.validate(unnamed);
	}

	@Test
	@DisplayName("a cursor's %ROWTYPE parameter, return value, OUT and IN OUT, on every version (#350)")
	void a_cursors_on_every_version() {
		assertThat(cursorRow.idOf(new ItemId(5L, "five"))).isEqualTo(5L);
		assertThat(cursorRow.echoItemId(new ItemId(2L, "two"))).isEqualTo(new ItemId(2L, "two"));
		assertThat(cursorRow.newItemId(3)).isEqualTo(new ItemId(3L, "new"));
		PlsqlOut<ItemId> out = new PlsqlOut<>();
		cursorRow.outItemId(out);
		assertThat(out.get()).isEqualTo(new ItemId(7L, "out"));
		PlsqlOut<ItemId> renamed = PlsqlOut.of(new ItemId(4L, "four"));
		cursorRow.renamedItemId(renamed);
		assertThat(renamed.get()).isEqualTo(new ItemId(4L, "renamed four"));
		PlsqlPackages.validate(cursorRow);
	}

	@Test
	@DisplayName("the %ROWTYPE of two tables of the same columns, each, in and out (#351)")
	void two_tables_of_the_same_columns() {
		SameColumns same = pkg(SameColumns.class);
		assertThat(same.labelOf(new Pair(1L, "one"))).isEqualTo("one");
		assertThat(same.copied(new Pair(2L, "two"))).isEqualTo(new Pair(2L, "copy of two"));
		PlsqlOut<Pair> relabeled = PlsqlOut.of(new Pair(3L, "three"));
		same.relabel(relabeled);
		assertThat(relabeled.get()).isEqualTo(new Pair(4L, "relabeled three"));
		PlsqlPackages.validate(same);
	}

	@Test
	@DisplayName("a table's %ROWTYPE and a cursor's of the same types, named otherwise, each by its own names")
	void a_tables_and_a_cursors_of_the_same_types() {
		Twins twins = pkg(Twins.class);
		assertThat(twins.codeOf(new Pair(8L, "eight"))).isEqualTo(8L);
		assertThat(twins.textOf(new Renamed(9L, "nine"))).isEqualTo("nine");
		PlsqlPackages.validate(twins);
	}

	@Test
	@DisplayName("a cursor's %ROWTYPE of another package, which the dictionary names from 18c on")
	void a_cursors_of_another_package_from_18c() {
		assumeTrue(DATABASE_MAJOR_VERSION >= 18, "before 18c, the dictionary names neither the package nor the cursor");
		assertThat(pkg(OtherCursorRow.class).idOf(new ItemId(6L, "six"))).isEqualTo(6L);
		PlsqlPackages.validate(pkg(OtherCursorRow.class));
	}

	@Test
	@DisplayName("before 18c, a %ROWTYPE that neither a table nor a cursor of the package matches is refused at the"
			+ " call and in validate")
	void without_a_table_or_a_cursor_of_its_shape_refused_before_18c() {
		assumeTrue(DATABASE_MAJOR_VERSION < 18, "the dictionary names a %ROWTYPE argument's table or cursor from 18c on");
		OtherCursorRow other = pkg(OtherCursorRow.class);
		assertThatThrownBy(() -> other.idOf(new ItemId(5L, "five"))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("P_VALUE is a %ROWTYPE")
				.hasMessageContaining("declare a RECORD type in the package's spec");
		assertThatThrownBy(() -> PlsqlPackages.validate(other)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("P_VALUE is a %ROWTYPE");
	}
}
