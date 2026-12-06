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
 * A {@code %ROWTYPE} where the dictionary names its table, and where it does not (#340). Before 18c, as on Oracle
 * 12.2, {@code ALL_ARGUMENTS} leaves the type of a {@code %ROWTYPE} parameter or return value empty, so the driver has
 * no name to bind it by: the call and {@code validate} refuse it, saying what to declare instead. As a collection's
 * element, the dictionary names it on every version, and it works. A cursor's {@code %ROWTYPE} is refused the same
 * before 18c; from 18c on it fails otherwise (#350). A RECORD with a {@code %ROWTYPE} field is #349.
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

	private static boolean rowtypeNamed() {
		return DATABASE_MAJOR_VERSION >= 18;
	}

	@Test
	@DisplayName("a collection of %ROWTYPE, on every version")
	void named_on_every_version() {
		assertThat(named.echoItems(List.of(ITEM))).containsExactly(ITEM);
		PlsqlPackages.validate(named);
	}

	@Test
	@DisplayName("a %ROWTYPE parameter, return value, OUT and IN OUT, from 18c on")
	void unnamed_from_18c_on() {
		assumeTrue(rowtypeNamed(), "the dictionary names a %ROWTYPE argument's table from 18c on");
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
	@DisplayName("before 18c, a cursor's %ROWTYPE parameter is refused as a table's is")
	void cursor_rowtype_refused_before_18c() {
		assumeTrue(!rowtypeNamed(), "before 18c, the dictionary does not name a %ROWTYPE argument's cursor");
		assertThatThrownBy(() -> cursorRow.idOf(new ItemId(5L, "five"))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("P_VALUE is a %ROWTYPE");
	}

	@Test
	@DisplayName("before 18c, each %ROWTYPE argument is refused at the call, saying what to declare instead")
	void unnamed_refused_before_18c() {
		assumeTrue(!rowtypeNamed(), "before 18c, the dictionary does not name a %ROWTYPE argument's table");
		assertThatThrownBy(() -> unnamed.echoItem(ITEM)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("P_VALUE is a %ROWTYPE")
				.hasMessageContaining("declare a RECORD type in the package's spec");
		assertThatThrownBy(() -> unnamed.descriptionOf(ITEM)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("P_VALUE is a %ROWTYPE");
		assertThatThrownBy(() -> unnamed.newItem(3)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("the return value is a %ROWTYPE");
		assertThatThrownBy(() -> unnamed.outItem(new PlsqlOut<>())).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("P_VALUE is a %ROWTYPE");
		assertThatThrownBy(() -> unnamed.renamedItem(PlsqlOut.of(ITEM))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("P_VALUE is a %ROWTYPE");
	}

	@Test
	@DisplayName("before 18c, validate finds the same %ROWTYPE arguments as the calls")
	void validate_refuses_before_18c() {
		assumeTrue(!rowtypeNamed(), "before 18c, the dictionary does not name a %ROWTYPE argument's table");
		assertThatThrownBy(() -> PlsqlPackages.validate(unnamed)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("5 methods of")
				.hasMessageContaining("P_VALUE is a %ROWTYPE")
				.hasMessageContaining("the return value is a %ROWTYPE");
	}
}
