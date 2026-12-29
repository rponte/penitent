package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.math.BigDecimal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A cursor's {@code %ROWTYPE} of another package (#382): of this schema's, as {@code FIXTURE_ROWTYPE_OTHER} takes one
 * (#350), through a synonym of it, and of another schema's, as a parameter, a return value, an {@code OUT} and an
 * {@code IN OUT}. From 18c on, the dictionary names its package and cursor; before, as on Oracle 12.2, the library finds
 * it by its exact types among the cursors of the packages the spec depends on, and names its columns as the argument's
 * fields. A cursor this user cannot see is refused there, as nothing tells it.
 */
class RowtypeOfAnotherPackageTest extends OracleIntegrationTest {

	/** FIXTURE_ROWTYPE_ARGS.ITEM_IDS%ROWTYPE. */
	record ItemId(Long id, String description) {
	}

	/** PENITENT_IT_CORE_OWNER.OWNER_ROW_CURSORS.ROWS_OF%ROWTYPE: a NUMBER(10), a VARCHAR2(30 CHAR), a NUMBER(10,2). */
	record OwnerRow(Long id, String label, BigDecimal amount) {
	}

	@PlsqlPackage("FIXTURE_ROWTYPE_OTHER")
	interface Other {
		long idOf(ItemId value);
	}

	@PlsqlPackage("FIXTURE_ROWTYPE_OTHERS")
	interface Others {
		long idViaSynonym(ItemId value);

		String labelOf(OwnerRow value);

		OwnerRow echoRow(OwnerRow value);

		void outRow(PlsqlOut<OwnerRow> value);

		void renamedRow(PlsqlOut<OwnerRow> value);
	}

	@PlsqlPackage(value = "OWNER_HIDDEN_CONSUMER", schema = "PENITENT_IT_CORE_OWNER")
	interface Hidden {
		long idOf(OwnerRow value);
	}

	private static final OwnerRow ROW = new OwnerRow(3L, "three", new BigDecimal("1.55"));

	@Test
	@DisplayName("a cursor's %ROWTYPE of another package of the schema")
	void of_another_package() {
		assumeTrue(DATABASE_MAJOR_VERSION >= 12, "Oracle 11.2 lists no package's cursors: a cursor's %ROWTYPE is"
				+ " refused there, as RowtypeArgumentsTest proves (#685)");
		Other other = pkg(Other.class);
		assertThat(other.idOf(new ItemId(6L, "six"))).isEqualTo(6L);
		PlsqlPackages.validate(other);
	}

	@Test
	@DisplayName("a cursor's %ROWTYPE of another package, named through a synonym of it")
	void through_a_synonym() {
		assumeTrue(DATABASE_MAJOR_VERSION >= 12, "Oracle 11.2 lists no package's cursors: a cursor's %ROWTYPE is"
				+ " refused there, as RowtypeArgumentsTest proves (#685)");
		Others others = pkg(Others.class);
		assertThat(others.idViaSynonym(new ItemId(8L, "eight"))).isEqualTo(8L);
	}

	@Test
	@DisplayName("a cursor's %ROWTYPE of another schema's package: parameter, return value, OUT and IN OUT, exactly")
	void of_another_schema() {
		assumeTrue(DATABASE_MAJOR_VERSION >= 12, "Oracle 11.2 lists no package's cursors: a cursor's %ROWTYPE is"
				+ " refused there, as RowtypeArgumentsTest proves (#685)");
		Others others = pkg(Others.class);
		assertThat(others.labelOf(ROW)).isEqualTo("three");
		OwnerRow echoed = others.echoRow(ROW);
		assertThat(echoed.id()).isEqualTo(3L);
		assertThat(echoed.label()).isEqualTo("three");
		assertThat(echoed.amount()).isEqualByComparingTo("1.55");
		PlsqlOut<OwnerRow> out = new PlsqlOut<>();
		others.outRow(out);
		assertThat(out.get().id()).isEqualTo(7L);
		assertThat(out.get().label()).isEqualTo("out");
		assertThat(out.get().amount()).isEqualByComparingTo("1.55");
		PlsqlOut<OwnerRow> renamed = PlsqlOut.of(ROW);
		others.renamedRow(renamed);
		assertThat(renamed.get().label()).isEqualTo("renamed three");
		assertThat(renamed.get().amount()).isEqualByComparingTo("1.55");
		PlsqlPackages.validate(others);
	}

	@Test
	@DisplayName("before 18c, a cursor's %ROWTYPE of a package this user cannot see is refused, at the call and in"
			+ " validate")
	void of_a_package_not_granted_refused_before_18c() {
		assumeTrue(DATABASE_MAJOR_VERSION < 18, "from 18c on, the dictionary names the argument's cursor");
		Hidden hidden = pkg(Hidden.class);
		assertThatThrownBy(() -> hidden.idOf(ROW)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("P_VALUE is a %ROWTYPE")
				.hasMessageContaining("declare a RECORD type in the package's spec");
		assertThatThrownBy(() -> PlsqlPackages.validate(hidden)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("P_VALUE is a %ROWTYPE");
	}
}
