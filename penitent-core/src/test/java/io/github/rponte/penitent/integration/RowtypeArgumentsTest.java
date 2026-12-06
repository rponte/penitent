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
 * fields, which makes the same call, so it works on every version. Without such a table, as for a cursor's
 * {@code %ROWTYPE}, the call and {@code validate} refuse it, saying what to declare instead; from 18c on, a cursor's
 * fails otherwise (#350). As a collection's element, the dictionary names it on every version. A RECORD with a
 * {@code %ROWTYPE} field is #349.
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
	@DisplayName("before 18c, a %ROWTYPE that no table matches, as a cursor's, is refused at the call and in validate")
	void without_a_table_of_its_shape_refused_before_18c() {
		assumeTrue(DATABASE_MAJOR_VERSION < 18, "the dictionary names a %ROWTYPE argument's table or cursor from 18c on");
		assertThatThrownBy(() -> cursorRow.idOf(new ItemId(5L, "five"))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("P_VALUE is a %ROWTYPE")
				.hasMessageContaining("declare a RECORD type in the package's spec");
		assertThatThrownBy(() -> PlsqlPackages.validate(cursorRow)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("P_VALUE is a %ROWTYPE");
	}
}
