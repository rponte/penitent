package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlAttr;
import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlIgnoreAttributes;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlType;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.internal.metadata.NotNullFields;

/**
 * A {@code NULL} sent into a RECORD's field that PL/SQL declares {@code NOT NULL} (#436). Neither the driver nor the
 * database refuses it, on any version, and a routine may then read the field as if it were not {@code NULL}: Oracle
 * 12.2 answers {@code IS NULL} and {@code NVL} from the declaration by default, and later versions in a routine
 * compiled at {@code PLSQL_OPTIMIZE_LEVEL} 1. PL/SQL itself never lets such a {@code NULL} in, so Penitent refuses it
 * before the call, naming the field, in every form a field is {@code NOT NULL}: written so, of a {@code NOT NULL}
 * subtype, and anchored to a {@code NOT NULL} item. No view of the dictionary tells it: Penitent asks the compiler.
 */
class NotNullFieldTest extends OracleIntegrationTest {

	/** KINDS_T: every field but FREE is NOT NULL, each in another form. */
	record Kinds(BigDecimal written, String free, Integer simple, BigDecimal subtyped,
			BigDecimal anchored, String text, LocalDate day) {

		static Kinds filled() {
			return new Kinds(BigDecimal.ONE, null, 0, BigDecimal.TEN, BigDecimal.ONE, "t", LocalDate.of(2026, 1, 2));
		}

		Kinds withWritten(BigDecimal value) {
			return new Kinds(value, free, simple, subtyped, anchored, text, day);
		}
	}

	/** INNER_T, whose X is NOT NULL. */
	record Inner(BigDecimal x, String y) {
	}

	/** OUTER_T: a RECORD holding INNER_T. */
	record Outer(String name, Inner inner) {
	}

	/** WITH_IB_T, without its INDEX BY field, L, which an associative array cannot be NULL, and is no NOT NULL. */
	@PlsqlIgnoreAttributes(value = "L", writesNull = true)
	record WithIndexBy(BigDecimal k) {
	}

	/** WIDE_T: 14 NOT NULL fields of 16, more than one block reports. */
	record Wide(Integer f01, Integer f02, Integer f03, Integer f04, Integer f05, Integer f06, Integer f07, Integer f08,
			Integer f09, Integer f10, Integer f11, Integer f12, Integer f13, Integer f14, Integer f15, Integer f16) {
	}

	/** "MixedRec", whose names need quotes. */
	record Mixed(@PlsqlAttr("camelNn") BigDecimal camelNn, @PlsqlAttr("free field") String freeField) {
	}

	/** FIXTURE_NN_ROW%ROWTYPE, whose column A is NOT NULL: a %ROWTYPE's field does not inherit it. */
	record Row(BigDecimal a, String b) {
	}

	/** KINDS_T without TEXT, which is NOT NULL, written NULL on every call. */
	@PlsqlIgnoreAttributes(value = "TEXT", writesNull = true)
	record KindsWithoutText(BigDecimal written, String free, Integer simple, BigDecimal subtyped,
			BigDecimal anchored, LocalDate day) {
	}

	@PlsqlPackage("FIXTURE_NOT_NULL")
	interface NotNulls {
		String seen(Kinds p);

		Kinds echo(Kinds p);

		void addOne(PlsqlOut<Kinds> p);

		BigDecimal countOf(List<Kinds> p);

		String seenOuter(Outer p);

		BigDecimal kOf(WithIndexBy p);

		BigDecimal sumOf(Wide p);

		BigDecimal camelOf(Mixed p);

		String seenRow(Row p);
	}

	@PlsqlPackage("FIXTURE_NOT_NULL")
	interface WithoutText {
		String seen(KindsWithoutText p);
	}

	interface Blocks {
		@PlsqlBlock("begin :result := FIXTURE_NOT_NULL.seen(:p); end;")
		String seen(@PlsqlType("FIXTURE_NOT_NULL.KINDS_T") Kinds p);
	}

	private final NotNulls notNulls = pkg(NotNulls.class);

	@Test
	@DisplayName("a record whose NOT NULL fields have values, and a NULL field that is not NOT NULL, go in")
	void filled() {
		assertThat(notNulls.seen(Kinds.filled())).isEqualTo("1/-/t");
		assertThat(notNulls.echo(Kinds.filled())).isEqualTo(Kinds.filled());
	}

	@Test
	@DisplayName("null in a field written NOT NULL is refused before the call, naming the field and the property")
	void written() {
		assertThatThrownBy(() -> notNulls.seen(Kinds.filled().withWritten(null)))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("WRITTEN of ")
				.hasMessageContaining("FIXTURE_NOT_NULL.KINDS_T is NOT NULL in PL/SQL, and Kinds.written is null:"
						+ " Penitent would send NULL there")
				.hasMessageContaining("PL/SQL itself refuses a NULL in such a field, at compile time")
				.hasMessageContaining("Oracle 12.2 and 19c do so by default, and 21c and later in a routine compiled at"
						+ " PLSQL_OPTIMIZE_LEVEL 1")
				.hasMessageEndingWith("or turn PlsqlFeature.CHECK_NOT_NULL_RECORD_FIELDS off, to send the NULL at"
						+ " that risk");
	}

	@Test
	@DisplayName("each form of NOT NULL: a subtype of STANDARD, one of the package, anchored, a text and a date")
	void every_form() {
		Kinds none = new Kinds(BigDecimal.ONE, null, null, null, null, null, null);

		assertThatThrownBy(() -> notNulls.seen(none))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("SIMPLE, SUBTYPED, ANCHORED, TEXT and DAY of ")
				.hasMessageContaining("are NOT NULL in PL/SQL, and Kinds.simple, Kinds.subtyped,"
						+ " Kinds.anchored, Kinds.text, Kinds.day are null");
	}

	@Test
	@DisplayName("an IN OUT, a collection's element and a @PlsqlBlock's value are refused the same")
	void every_place() {
		assumePackageTypesBound();
		assertThatThrownBy(() -> notNulls.addOne(PlsqlOut.of(Kinds.filled().withWritten(null))))
				.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("WRITTEN of ");
		assertThatThrownBy(() -> notNulls.countOf(List.of(Kinds.filled(), Kinds.filled().withWritten(null))))
				.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("WRITTEN of ");
		assertThatThrownBy(() -> pkg(Blocks.class).seen(Kinds.filled().withWritten(null)))
				.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("WRITTEN of ");

		PlsqlOut<Kinds> filled = PlsqlOut.of(Kinds.filled());
		notNulls.addOne(filled);
		assertThat(filled.get().written()).isEqualByComparingTo("2");
		assertThat(pkg(Blocks.class).seen(Kinds.filled())).isEqualTo("1/-/t");
	}

	@Test
	@DisplayName("a null record where it is sent as one of NULL fields, an element or a field, with a NOT NULL field")
	void null_records() {
		assertThatThrownBy(() -> notNulls.countOf(Arrays.asList(Kinds.filled(), null)))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("element 2 of ")
				.hasMessageContaining("is null, which Penitent sends as a ")
				.hasMessageContaining("WRITTEN, SIMPLE, SUBTYPED, ANCHORED, TEXT and DAY are NOT NULL");
		assertThatThrownBy(() -> notNulls.seenOuter(new Outer("a", null)))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("INNER of ")
				.hasMessageContaining("is null, which Penitent sends as a ")
				.hasMessageContaining("X is NOT NULL");
		assertThatThrownBy(() -> notNulls.seenOuter(new Outer("a", new Inner(null, "y"))))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("X of ").hasMessageContaining("INNER_T is NOT NULL");

		assertThat(notNulls.seenOuter(new Outer(null, new Inner(BigDecimal.ONE, null)))).isEqualTo("-/1");
	}

	@Test
	@DisplayName("a record parameter sent null, which the routine reads as NULL fields, a NOT NULL one included")
	void null_parameter() {
		assumePackageTypesBound();
		assertThatThrownBy(() -> notNulls.seen(null))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("P is null, which Penitent sends as a ")
				.hasMessageContaining("FIXTURE_NOT_NULL.KINDS_T of NULL fields")
				.hasMessageContaining("PL/SQL accepts NULL for a whole record, as RETURN NULL or a NULL argument, and"
						+ " its fields are then NULL, the NOT NULL ones included")
				.hasMessageContaining("Oracle 12.2 and 19c do so by default")
				.hasMessageEndingWith("or turn PlsqlFeature.CHECK_NOT_NULL_RECORD_FIELDS off, to send the NULL at"
						+ " that risk");
		assertThatThrownBy(() -> notNulls.addOne(new PlsqlOut<>()))
				.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("P is null");
		assertThatThrownBy(() -> pkg(Blocks.class).seen(null))
				.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("is null");
	}

	@Test
	@DisplayName("an INDEX BY field ignored with writesNull, which the compiler takes for a NOT NULL one, is not")
	void index_by() {
		assertThat(notNulls.kOf(new WithIndexBy(BigDecimal.TEN))).isEqualByComparingTo("10");
	}

	@Test
	@DisplayName("a record of more NOT NULL fields than a block reports: each is found, the last ones too")
	void wide() {
		Wide filled = new Wide(1, 1, null, 1, 1, 1, 1, 1, 1, 1, 1, null, 1, 1, 1, null);
		assertThat(notNulls.sumOf(filled)).isEqualByComparingTo("13");

		assertThatThrownBy(() -> notNulls.sumOf(new Wide(1, 1, null, 1, 1, 1, 1, 1, 1, 1, 1, null, 1, 1, null, null)))
				.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("F15 of ");
		assertThatThrownBy(() -> notNulls.sumOf(new Wide(null, null, null, null, null, null, null, null, null, null,
				null, null, null, null, null, null)))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("F01, F02, F04, F05, F06, F07, F08, F09, F10, F11, F13, F14 and F15 of ");
	}

	@Test
	@DisplayName("names in quotes, as the dictionary spells them")
	void quoted_names() {
		assertThat(notNulls.camelOf(new Mixed(BigDecimal.ONE, null))).isEqualByComparingTo("1");
		assertThatThrownBy(() -> notNulls.camelOf(new Mixed(null, "x")))
				.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("camelNn of ");
	}

	@Test
	@DisplayName("a %ROWTYPE does not inherit a column's NOT NULL: its field takes a NULL, which PL/SQL reads")
	void rowtype() {
		assertThat(notNulls.seenRow(new Row(null, "b"))).isEqualTo("null/b");
	}

	@Test
	@DisplayName("a NOT NULL field ignored with writesNull, NULL on every call: refused by validate and by a call")
	void ignored_with_writes_null() {
		String message = "TEXT of " + OracleUnderTest.USER.toUpperCase() + ".FIXTURE_NOT_NULL.KINDS_T is NOT NULL in"
				+ " PL/SQL, and KindsWithoutText ignores it with @PlsqlIgnoreAttributes(writesNull = true): Penitent"
				+ " would send NULL there on every call.";
		assertThatThrownBy(() -> PlsqlPackages.validate(pkg(WithoutText.class)))
				.isInstanceOf(PlsqlMappingException.class).hasMessageContaining(message)
				.hasMessageContaining("or build the record in a @PlsqlBlock");
		KindsWithoutText value = new KindsWithoutText(BigDecimal.ONE, null, 0, BigDecimal.ONE, BigDecimal.ONE,
				LocalDate.of(2026, 1, 2));
		assertThatThrownBy(() -> pkg(WithoutText.class).seen(value))
				.isInstanceOf(PlsqlMappingException.class).hasMessageContaining(message);
	}

	@Test
	@DisplayName("validate asks which fields are NOT NULL for every record a method sends, nested ones included: a call"
			+ " after it, with a null or without, compiles no block")
	void validate_asks_up_front() {
		NotNulls fresh = pkg(NotNulls.class);
		long before = NotNullFields.blocksCompiled();
		PlsqlPackages.validate(fresh);
		long validated = NotNullFields.blocksCompiled();
		assertThat(validated).as("blocks compiled by validate").isGreaterThan(before);

		assertThatThrownBy(() -> fresh.sumOf(new Wide(1, 1, null, 1, 1, 1, 1, 1, 1, 1, 1, null, 1, 1, null, null)))
				.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("F15 of ");
		assertThatThrownBy(() -> fresh.seenOuter(new Outer("a", new Inner(null, "y"))))
				.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("X of ");
		assertThatThrownBy(() -> fresh.countOf(Arrays.asList(Kinds.filled(), null)))
				.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("element 2 of ");
		assertThat(fresh.seen(Kinds.filled())).isEqualTo("1/-/t");
		assertThat(fresh.camelOf(new Mixed(BigDecimal.ONE, null))).isEqualByComparingTo("1");
		assertThat(NotNullFields.blocksCompiled()).as("blocks compiled by the calls after validate").isEqualTo(validated);
	}

	/** FIXTURE_NOT_NULL_CUT.EIGHT_T: 8 NOT NULL fields, then 2 free ones. */
	record Eight(Integer n1, Integer n2, Integer n3, Integer n4, Integer n5, Integer n6, Integer n7, Integer n8,
			Integer f9, Integer f10) {
	}

	@PlsqlPackage("FIXTURE_NOT_NULL_CUT")
	interface Cut {
		BigDecimal sumOf(Eight p);
	}

	@Test
	@DisplayName("validate asks about every RECORD of the interface in one round trip, nested ones included (#479)")
	void validate_in_one_round_trip() {
		NotNulls fresh = pkg(NotNulls.class);
		long rounds = NotNullFields.roundTrips();
		long blocks = NotNullFields.blocksCompiled();

		PlsqlPackages.validate(fresh);

		// KINDS_T, OUTER_T and INNER_T, WITH_IB_T, WIDE_T in 2 blocks, MixedRec: no %ROWTYPE
		assertThat(NotNullFields.roundTrips() - rounds).as("round trips").isEqualTo(1);
		assertThat(NotNullFields.blocksCompiled() - blocks).as("blocks").isEqualTo(7);
	}

	@Test
	@DisplayName("a method's first call asks about every RECORD it sends in one round trip, a nested one included")
	void first_call_in_one_round_trip() {
		NotNulls fresh = pkg(NotNulls.class);
		long rounds = NotNullFields.roundTrips();

		assertThat(fresh.seenOuter(new Outer("a", new Inner(BigDecimal.ONE, null)))).isEqualTo("a/1");

		// OUTER_T and INNER_T
		assertThat(NotNullFields.roundTrips() - rounds).as("round trips").isEqualTo(1);
	}

	@Test
	@DisplayName("a block whose errors come back as many as the database may cut is asked again from the field after"
			+ " the last one reported, in a second round trip: the free fields after it are found free")
	void a_list_that_may_be_cut() {
		Cut cut = pkg(Cut.class);
		long rounds = NotNullFields.roundTrips();
		long blocks = NotNullFields.blocksCompiled();

		PlsqlPackages.validate(cut);

		assertThat(NotNullFields.roundTrips() - rounds).as("round trips").isEqualTo(2);
		assertThat(NotNullFields.blocksCompiled() - blocks).as("blocks").isEqualTo(2);
		assertThat(cut.sumOf(new Eight(1, 1, 1, 1, 1, 1, 1, 1, null, null))).isEqualByComparingTo("8");
		assertThatThrownBy(() -> cut.sumOf(new Eight(1, 1, 1, 1, 1, 1, 1, null, 1, 1)))
				.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("N8 of ");
	}

	@Test
	@DisplayName("validate passes a record whose NOT NULL fields are all mapped")
	void validate_passes() {
		assertThatCode(() -> PlsqlPackages.validate(notNulls)).doesNotThrowAnyException();
	}
}
