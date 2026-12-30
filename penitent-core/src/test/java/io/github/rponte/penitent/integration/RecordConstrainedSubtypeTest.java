package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlType;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A RECORD with a field of an integer subtype of PL/SQL with a {@code RANGE} (#478): {@code NATURAL},
 * {@code NATURALN}, {@code POSITIVE}, {@code POSITIVEN} and {@code SIGNTYPE} of {@code STANDARD}, a package's subtype
 * of one, and a {@code SUBTYPE ... IS PLS_INTEGER RANGE}. The database does not describe such a record to the driver,
 * which fails with {@code ORA-17060} sending it and reading it, on every version and driver measured. Penitent refuses
 * it before the call, naming its integer fields, one of which is the cause, as the dictionary names every integer
 * subtype alike; a record of {@code PLS_INTEGER}, {@code BINARY_INTEGER} and their subtypes without a {@code RANGE} still goes.
 */
class RecordConstrainedSubtypeTest extends OracleIntegrationTest {

	/** A record of one field: NAT_T, NATN_T, POS_T, POSN_T, SIGN_T, MY_NAT_REC_T or SMALL_REC_T. */
	record One(Integer a) {
	}

	/** ALL_T: every subtype of STANDARD, and a field the driver describes. */
	record All(Integer nat, Integer natn, Integer pos, Integer posn, Integer sign, String name) {

		static All filled() {
			return new All(0, 0, 1, 1, -1, "n");
		}
	}

	/** OUTER_T: a record holding ALL_T. */
	record Outer(String label, All inner) {
	}

	/** PLAIN_T: the integer types of PL/SQL without a RANGE, which the database describes. */
	record Plain(Integer bin, Integer pls, Integer simple, Integer plsNn, Integer sub) {
	}

	@PlsqlPackage("FIXTURE_REC_SUBTYPES")
	interface Subtypes {
		String ofNat(One p);

		String ofNatn(One p);

		String ofPos(One p);

		String ofPosn(One p);

		String ofSign(One p);

		String ofMyNat(One p);

		String ofSmall(One p);

		String seen(All p);

		All echo(All p);

		All made(int base);

		void fill(int base, PlsqlOut<All> p);

		void addOne(PlsqlOut<All> p);

		int countOf(List<All> p);

		String seenOuter(Outer p);

		int calls();
	}

	@PlsqlPackage("FIXTURE_REC_SUBTYPES")
	interface Made {
		All made(int base);
	}

	@PlsqlPackage("FIXTURE_REC_SUBTYPES")
	interface Plains {
		Plain plainEcho(Plain p);
	}

	interface Blocks {
		@PlsqlBlock("begin :result := FIXTURE_REC_SUBTYPES.seen(:p); end;")
		String seen(@PlsqlType("FIXTURE_REC_SUBTYPES.ALL_T") All p);

		@PlsqlBlock(value = "begin :result := FIXTURE_REC_SUBTYPES.made(:base); end;",
				resultType = "FIXTURE_REC_SUBTYPES.ALL_T")
		All made(int base);

		@PlsqlBlock("declare r FIXTURE_REC_SUBTYPES.all_t; begin r.nat := :nat; r.natn := :natn; r.pos := :pos;"
				+ " r.posn := :posn; r.sign := :sign; :result := FIXTURE_REC_SUBTYPES.seen(r); end;")
		String seenFromScalars(Integer nat, Integer natn, Integer pos, Integer posn, Integer sign);
	}

	private final Subtypes subtypes = pkg(Subtypes.class);

	private static String type(String name) {
		return OracleUnderTest.USER.toUpperCase() + ".FIXTURE_REC_SUBTYPES." + name;
	}

	@Test
	@DisplayName("a record with a NATURAL field is refused before the call, naming it, its field and a way out")
	void message() {
		assumePackageTypesBound();
		assertThatThrownBy(() -> subtypes.ofNat(new One(0)))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessage("ofNat(One): " + type("NAT_T") + " cannot be sent nor read (ORA-17060): its field A is of an"
						+ " integer subtype with a RANGE, such as NATURAL, POSITIVE or SIGNTYPE, and the database cannot"
						+ " describe such a RECORD to the driver. Declare A PLS_INTEGER, or build the record in a"
						+ " @PlsqlBlock from scalars, as in declare r FIXTURE_REC_SUBTYPES.NAT_T; begin r.A := :a; ... end;");
	}

	@Test
	@DisplayName("a record of several integer fields: one of them is the cause, and that field is the one to declare")
	void message_of_several() {
		assumePackageTypesBound();
		assertThatThrownBy(() -> subtypes.seen(All.filled()))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessage("seen(All): " + type("ALL_T") + " cannot be sent nor read (ORA-17060): one of its fields NAT,"
						+ " NATN, POS, POSN or SIGN is of an integer subtype with a RANGE, such as NATURAL, POSITIVE or"
						+ " SIGNTYPE, and the database cannot describe such a RECORD to the driver. Declare that field"
						+ " PLS_INTEGER, or build the record in a @PlsqlBlock from scalars, as in declare r"
						+ " FIXTURE_REC_SUBTYPES.ALL_T; begin r.NAT := :nat; ... end;");
	}

	@Test
	@DisplayName("each subtype with a RANGE: of STANDARD, NOT NULL or not, a package's subtype of one, and a RANGE of its own")
	void each_subtype() {
		assumePackageTypesBound();
		assertRefused(() -> subtypes.ofNat(new One(0)), "NAT_T", "its field A is");
		assertRefused(() -> subtypes.ofNatn(new One(0)), "NATN_T", "its field A is");
		assertRefused(() -> subtypes.ofNatn(new One(null)), "NATN_T", "its field A is");
		assertRefused(() -> subtypes.ofPos(new One(1)), "POS_T", "its field A is");
		assertRefused(() -> subtypes.ofPosn(new One(1)), "POSN_T", "its field A is");
		assertRefused(() -> subtypes.ofSign(new One(-1)), "SIGN_T", "its field A is");
		assertRefused(() -> subtypes.ofMyNat(new One(3)), "MY_NAT_REC_T", "its field A is");
		assertRefused(() -> subtypes.ofSmall(new One(10)), "SMALL_REC_T", "its field A is");
	}

	@Test
	@DisplayName("a record of every subtype: sent, returned, OUT and IN OUT, each refused, and the routine never runs")
	void every_direction() {
		assumePackageTypesBound();
		int before = subtypes.calls();
		String fields = "one of its fields NAT, NATN, POS, POSN or SIGN is";

		assertRefused(() -> subtypes.seen(All.filled()), "ALL_T", fields);
		assertRefused(() -> subtypes.echo(All.filled()), "ALL_T", fields);
		assertRefused(() -> pkg(Made.class).made(0), "ALL_T", fields);
		assertRefused(() -> subtypes.fill(1, new PlsqlOut<>()), "ALL_T", fields);
		assertRefused(() -> subtypes.addOne(PlsqlOut.of(All.filled())), "ALL_T", fields);

		assertThat(subtypes.calls()).as("calls of MADE and FILL logged").isEqualTo(before);
	}

	@Test
	@DisplayName("a collection of such records, a record holding one, and a @PlsqlBlock's value and result")
	void every_place() {
		assumePackageTypesBound();
		String fields = "one of its fields NAT, NATN, POS, POSN or SIGN is";
		int before = subtypes.calls();

		assertRefused(() -> subtypes.countOf(List.of(All.filled())), "ALL_T", fields);
		assertRefused(() -> subtypes.seenOuter(new Outer("o", All.filled())), "ALL_T", fields);
		assertRefused(() -> pkg(Blocks.class).seen(All.filled()), "ALL_T", fields);
		assertRefused(() -> pkg(Blocks.class).made(0), "ALL_T", fields);

		assertThat(subtypes.calls()).as("calls of MADE logged").isEqualTo(before);
	}

	@Test
	@DisplayName("validate refuses it too, before any call")
	void validate() {
		assumePackageTypesBound();
		assertThatThrownBy(() -> PlsqlPackages.validate(pkg(Made.class)))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("made(int): " + type("ALL_T") + " cannot be sent nor read (ORA-17060)");
	}

	@Test
	@DisplayName("the way out: a @PlsqlBlock builds the record from scalars, and PL/SQL checks each RANGE")
	void way_out() {
		assertThat(pkg(Blocks.class).seenFromScalars(0, 0, 1, 1, -1)).isEqualTo("0/0/1/1/-1/-");
		assertThatThrownBy(() -> pkg(Blocks.class).seenFromScalars(-1, 0, 1, 1, -1))
				.hasMessageContaining("ORA-06502");
	}

	@Test
	@DisplayName("a record of PLS_INTEGER, BINARY_INTEGER, SIMPLE_INTEGER, NOT NULL and a subtype without a RANGE goes")
	void without_range() {
		Plain plain = new Plain(-1, 2_147_483_647, 3, 4, -2_147_483_648);
		assertThat(pkg(Plains.class).plainEcho(plain)).isEqualTo(plain);
	}

	private static void assertRefused(ThrowingCallable call, String type, String fields) {
		assertThatThrownBy(call)
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("): " + type(type) + " cannot be sent nor read (ORA-17060): ")
				.hasMessageContaining(fields + " of an integer subtype with a RANGE");
	}
}
