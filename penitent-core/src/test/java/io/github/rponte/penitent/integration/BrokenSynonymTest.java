package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.math.BigDecimal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.ThrowingSupplier;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.PlsqlSchema;
import io.github.rponte.penitent.PlsqlType;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A synonym of this database that leads to nothing a call can use (#75): to a name that is not there, to another kind
 * of object, to one not granted, or into a cycle. Before, each failed naming the synonym as if it were not there, "does
 * not exist or is not visible to this user", where the synonym is; now the message says where it points.
 */
class BrokenSynonymTest extends OracleIntegrationTest {

	private static final String NOT_A_PACKAGE = ", which is not a package this user may use: it does not exist, it is"
			+ " another kind of object, or it was not granted to this user";

	private static final String GENERIC = "does not exist or is not visible to this user";

	@PlsqlPackage("BROKEN_PKG_SYN")
	interface Dangling {
		BigDecimal answer();
	}

	@PlsqlPackage("BROKEN_CHAIN_SYN")
	interface DanglingChain {
		BigDecimal answer();
	}

	@PlsqlPackage("BROKEN_PUB_SYN")
	interface DanglingPublic {
		BigDecimal answer();
	}

	@PlsqlSchema
	interface DanglingStandalone {
		@PlsqlRoutine("BROKEN_FN_SYN")
		BigDecimal answer();
	}

	@PlsqlPackage("TABLE_AS_PKG_SYN")
	interface ATable {
		BigDecimal answer();
	}

	@PlsqlPackage("NOGRANT_PKG_SYN")
	interface NotGranted {
		BigDecimal answer();
	}

	@PlsqlPackage("CYCLE_SYN_A")
	interface Cycle {
		BigDecimal answer();
	}

	@PlsqlPackage("INTO_CYCLE_SYN")
	interface IntoCycle {
		BigDecimal answer();
	}

	@PlsqlType("BROKEN_TYPE_SYN")
	public record Address(String street) {
	}

	public record Rec(BigDecimal id) {
	}

	interface Blocks {
		@PlsqlBlock("begin :result := :address.street; end;")
		String streetOf(Address address);

		@PlsqlBlock("begin :result := :value.id; end;")
		BigDecimal idOf(@PlsqlType("BROKEN_PKG_SYN.REC_T") Rec value);
	}

	private static String refusal(ThrowingSupplier<?> call) {
		Throwable thrown = catchThrowable(() -> call.get());
		assertThat(thrown).isInstanceOf(PlsqlMappingException.class);
		return thrown.getMessage();
	}

	@Nested
	@DisplayName("A package or a routine: refused saying where the synonym points")
	class Routines {

		@Test
		@DisplayName("a synonym of a name that is not there")
		void dangling() {
			assertThat(refusal(PlsqlPackages.create(Dangling.class, DATA_SOURCE)::answer))
					.contains("package BROKEN_PKG_SYN is a synonym of PENITENT_IT_CORE.BROKEN_NOTHING_PKG" + NOT_A_PACKAGE)
					.doesNotContain(GENERIC);
		}

		@Test
		@DisplayName("a synonym of that synonym, and a public one: the name at the end of the chain")
		void chain_and_public() {
			assertThat(refusal(PlsqlPackages.create(DanglingChain.class, DATA_SOURCE)::answer))
					.contains("package BROKEN_CHAIN_SYN is a synonym of PENITENT_IT_CORE.BROKEN_NOTHING_PKG"
							+ NOT_A_PACKAGE);
			assertThat(refusal(PlsqlPackages.create(DanglingPublic.class, DATA_SOURCE)::answer))
					.contains("package BROKEN_PUB_SYN is a synonym of PENITENT_IT_CORE_OWNER.BROKEN_NOTHING_PKG"
							+ NOT_A_PACKAGE);
		}

		@Test
		@DisplayName("a standalone routine's synonym of a name that is not there")
		void standalone() {
			assertThat(refusal(PlsqlPackages.create(DanglingStandalone.class, DATA_SOURCE)::answer))
					.contains("standalone routine BROKEN_FN_SYN is a synonym of PENITENT_IT_CORE.BROKEN_NOTHING_FN,"
							+ " which is not a function or a procedure this user may use")
					.doesNotContain(GENERIC);
		}

		@Test
		@DisplayName("a synonym of a table, named as a package")
		void another_kind() {
			assertThat(refusal(PlsqlPackages.create(ATable.class, DATA_SOURCE)::answer))
					.contains("package TABLE_AS_PKG_SYN is a synonym of PENITENT_IT_CORE.BROKEN_A_TABLE" + NOT_A_PACKAGE);
		}

		@Test
		@DisplayName("a synonym of a package not granted to this user")
		void not_granted() {
			assertThat(refusal(PlsqlPackages.create(NotGranted.class, DATA_SOURCE)::answer))
					.contains("package NOGRANT_PKG_SYN is a synonym of PENITENT_IT_CORE_OWNER.NOGRANT_PKG" + NOT_A_PACKAGE);
		}

		@Test
		@DisplayName("a cycle of synonyms, and a synonym that leads into one: the cycle, as Oracle names it")
		void cycle() {
			assertThat(refusal(PlsqlPackages.create(Cycle.class, DATA_SOURCE)::answer))
					.contains("package CYCLE_SYN_A leads to a cycle of synonyms, PENITENT_IT_CORE.CYCLE_SYN_A ->"
							+ " PENITENT_IT_CORE.CYCLE_SYN_B -> PENITENT_IT_CORE.CYCLE_SYN_A, which Oracle refuses as"
							+ " resolving to itself, ORA-01775")
					.doesNotContain(GENERIC);
			assertThat(refusal(PlsqlPackages.create(IntoCycle.class, DATA_SOURCE)::answer))
					.contains("package INTO_CYCLE_SYN leads to a cycle of synonyms, PENITENT_IT_CORE.INTO_CYCLE_SYN ->"
							+ " PENITENT_IT_CORE.CYCLE_SYN_A -> PENITENT_IT_CORE.CYCLE_SYN_B ->"
							+ " PENITENT_IT_CORE.CYCLE_SYN_A");
		}

		@Test
		@DisplayName("validate refuses each alike")
		void validated() {
			assertThatThrownBy(() -> PlsqlPackages.validate(PlsqlPackages.create(Dangling.class, DATA_SOURCE)))
					.isInstanceOf(PlsqlMappingException.class)
					.hasMessageContaining("package BROKEN_PKG_SYN is a synonym of PENITENT_IT_CORE.BROKEN_NOTHING_PKG"
							+ NOT_A_PACKAGE);
			assertThatThrownBy(() -> PlsqlPackages.validate(PlsqlPackages.create(Cycle.class, DATA_SOURCE)))
					.isInstanceOf(PlsqlMappingException.class)
					.hasMessageContaining("package CYCLE_SYN_A leads to a cycle of synonyms");
		}
	}

	@Nested
	@DisplayName("A type a block declares: refused saying where the synonym points")
	class Types {

		final Blocks blocks = PlsqlPackages.create(Blocks.class, DATA_SOURCE);

		@Test
		@DisplayName("an OBJECT type's synonym of a name that is not there")
		void object_type() {
			assertThat(refusal(() -> blocks.streetOf(new Address("x"))))
					.contains("type BROKEN_TYPE_SYN is a synonym of PENITENT_IT_CORE.BROKEN_NOTHING_T, which is not a"
							+ " type this user may use")
					.doesNotContain("does not exist, has no attributes");
		}

		@Test
		@DisplayName("a package's type, through the package's synonym of a name that is not there")
		void package_type() {
			assertThat(refusal(() -> blocks.idOf(new Rec(BigDecimal.ONE))))
					.contains("package BROKEN_PKG_SYN is a synonym of PENITENT_IT_CORE.BROKEN_NOTHING_PKG" + NOT_A_PACKAGE);
		}
	}
}
