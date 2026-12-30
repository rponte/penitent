package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlType;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A RECORD field sent {@code null} from Java (#368). PL/SQL has no {@code NULL} record: assigning {@code NULL} to one
 * sets each of its fields to {@code NULL}, recursively, and {@code IS NULL} on one does not compile. A field sent as a
 * {@code null} attribute reached PL/SQL marked null in a way the code cannot see, and whatever the code wrote into it
 * field by field was lost on the way back. It goes as a RECORD of {@code NULL} fields, which is what {@code NULL} is
 * for a record in PL/SQL; an OBJECT and a collection field, which can be {@code NULL} there, stay {@code null}.
 */
class RecordNullFieldTest extends OracleIntegrationTest {

	/** QUOTE_T, and DEFAULTED_T, whose UF defaults to 'XX'. */
	record Quote(BigDecimal value, String uf) {
	}

	/** LEG_T: a RECORD holding a RECORD. */
	record Leg(String origin, Quote quote) {
	}

	/** TRIP_T: a RECORD holding a RECORD holding a RECORD. */
	record Trip(String name, Leg leg) {
	}

	/** WITH_DEFAULT_T: its QUOTE is a DEFAULTED_T. */
	record WithDefault(String origin, Quote quote) {
	}

	/** ADDRESS_T. */
	record Address(String street, Integer num) {
	}

	/** WITH_OBJECT_T: an OBJECT field, which PL/SQL may hold NULL. */
	record WithObject(String origin, Address address) {
	}

	/** WITH_LIST_T: a collection field, which PL/SQL may hold NULL. */
	record WithList(String origin, List<String> names) {
	}

	/** FIXTURE_ITEM%ROWTYPE. */
	record Item(Long id, String description, BigDecimal quantity, LocalDate registeredAt) {
	}

	/** HOLDER_T: a %ROWTYPE field (#349). */
	record Holder(Item item, String note) {
	}

	@PlsqlPackage("FIXTURE_RECORD_NULLS")
	interface Nulls {
		Leg echoLeg(Leg value);

		Leg fillLeg(Leg value);

		Quote filledQuote(Leg value);

		String seen(Leg value);

		void fillInOut(PlsqlOut<Leg> value);

		void fillOut(PlsqlOut<Leg> value);

		Quote fillTop(Quote value);

		Trip echoTrip(Trip value);

		Trip fillTrip(Trip value);

		List<Leg> fillLegs(List<Leg> value);

		WithDefault fillDefaulted(WithDefault value);

		WithDefault fillStrict(WithDefault value);

		Quote fillStrictTop(Quote value);

		WithObject echoWithObject(WithObject value);

		String writeIntoObject(WithObject value);

		WithList echoWithList(WithList value);

		Holder fillHolder(Holder value);
	}

	interface Blocks {
		@PlsqlBlock(value = "declare l FIXTURE_RECORD_NULLS.leg_t := :value; begin l.quote.uf := 'SP'; :result := l; end;",
				resultType = "FIXTURE_RECORD_NULLS.LEG_T")
		Leg fill(@PlsqlType("FIXTURE_RECORD_NULLS.LEG_T") Leg value);

		@PlsqlBlock("begin FIXTURE_RECORD_NULLS.fill_in_out(:value); end;")
		void fillInOut(@PlsqlType("FIXTURE_RECORD_NULLS.LEG_T") PlsqlOut<Leg> value);
	}

	private final Nulls nulls = pkg(Nulls.class);

	private static final Quote EMPTY = new Quote(null, null);

	private static final Quote FILLED = new Quote(null, "SP");

	@Test
	@DisplayName("a field written field by field comes back, sent null as it is sent as a RECORD of nulls")
	void written_field_by_field() {
		assertThat(nulls.fillLeg(new Leg("RJ", null))).isEqualTo(new Leg("RJ", FILLED));
		assertThat(nulls.fillLeg(new Leg("RJ", EMPTY))).isEqualTo(new Leg("RJ", FILLED));
		assertThat(nulls.filledQuote(new Leg("RJ", null))).isEqualTo(FILLED);
	}

	@Test
	@DisplayName("PL/SQL reads a field sent null as NULL fields, and its write")
	void read_in_plsql() {
		assertThat(nulls.seen(new Leg("RJ", null))).isEqualTo("uf=- value=-, then uf=SP");
	}

	@Test
	@DisplayName("handed back untouched, a field sent null reads as a RECORD of nulls, as a RECORD built in PL/SQL does")
	void handed_back() {
		assertThat(nulls.echoLeg(new Leg("RJ", null))).isEqualTo(new Leg("RJ", EMPTY));
		assertThat(nulls.echoLeg(new Leg("RJ", EMPTY))).isEqualTo(new Leg("RJ", EMPTY));
	}

	@Test
	@DisplayName("as an IN OUT, written field by field")
	void in_out() {
		PlsqlOut<Leg> value = PlsqlOut.of(new Leg("RJ", null));
		nulls.fillInOut(value);
		assertThat(value.get()).isEqualTo(new Leg("RJ", FILLED));
	}

	@Test
	@DisplayName("control: an OUT, which Java does not send, and a RECORD sent null at the top")
	void out_and_top() {
		PlsqlOut<Leg> value = new PlsqlOut<>();
		nulls.fillOut(value);
		assertThat(value.get()).isEqualTo(new Leg("RJ", FILLED));
		assertThat(nulls.fillTop(null)).isEqualTo(FILLED);
	}

	@Test
	@DisplayName("two levels deep: a RECORD field sent null whose own field is a RECORD, and one sent with it null")
	void two_levels() {
		Trip filled = new Trip("t", new Leg("RJ", FILLED));
		assertThat(nulls.fillTrip(new Trip("t", null))).isEqualTo(filled);
		assertThat(nulls.fillTrip(new Trip("t", new Leg(null, null)))).isEqualTo(filled);
		assertThat(nulls.echoTrip(new Trip("t", null))).isEqualTo(new Trip("t", new Leg(null, EMPTY)));
	}

	@Test
	@DisplayName("in a collection's elements, a field sent null and an element sent null")
	void in_a_collection() {
		List<Leg> sent = Arrays.asList(new Leg("RJ", null), new Leg("CE", new Quote(BigDecimal.ONE, "MG")), null);
		assertThat(nulls.fillLegs(sent)).containsExactly(new Leg("RJ", FILLED),
				new Leg("CE", new Quote(BigDecimal.ONE, "SP")), new Leg(null, FILLED));
	}

	@Test
	@DisplayName("a field whose type has a default goes as NULL fields, as assigning NULL to it in PL/SQL does")
	void a_type_with_a_default() {
		assertThat(nulls.fillDefaulted(new WithDefault("RJ", null)))
				.isEqualTo(new WithDefault("RJ", new Quote(BigDecimal.ONE, null)));
	}

	@Test
	@DisplayName("a NOT NULL field would get NULL, sent null, as a RECORD of nulls or at the top, which the bind does not"
			+ " check: refused before the call (#436)")
	void a_not_null_field() {
		assertThatThrownBy(() -> nulls.fillStrict(new WithDefault("RJ", null)))
				.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("QUOTE of ")
				.hasMessageContaining("UF is NOT NULL in PL/SQL");
		assertThatThrownBy(() -> nulls.fillStrict(new WithDefault("RJ", EMPTY)))
				.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("UF of ")
				.hasMessageContaining("is NOT NULL in PL/SQL, and Quote.uf is null");
		assertThatThrownBy(() -> nulls.fillStrictTop(null))
				.isInstanceOf(PlsqlMappingException.class).hasMessageContaining("P_VALUE is null");
		assertThat(nulls.fillStrict(new WithDefault("RJ", new Quote(null, "SP"))))
				.isEqualTo(new WithDefault("RJ", new Quote(BigDecimal.ONE, "SP")));
	}

	@Test
	@DisplayName("control: an OBJECT field stays null, and writing into it raises ORA-06530; a collection stays null")
	void object_and_collection_fields() {
		assertThat(nulls.echoWithObject(new WithObject("RJ", null))).isEqualTo(new WithObject("RJ", null));
		assertThat(nulls.writeIntoObject(new WithObject("RJ", null))).isEqualTo("ORA-06530");
		assertThat(nulls.echoWithList(new WithList("RJ", null))).isEqualTo(new WithList("RJ", null));
	}

	@Test
	@DisplayName("a %ROWTYPE field sent null, written column by column")
	void a_rowtype_field() {
		assertThat(nulls.fillHolder(new Holder(null, "n")))
				.isEqualTo(new Holder(new Item(null, "filled", null, null), "n"));
	}

	@Test
	@DisplayName("in a block, as a parameter, and as an IN OUT handed to a procedure")
	void in_a_block() {
		assumePackageTypesBound();
		Blocks blocks = pkg(Blocks.class);
		assertThat(blocks.fill(new Leg("RJ", null))).isEqualTo(new Leg("RJ", FILLED));

		PlsqlOut<Leg> value = PlsqlOut.of(new Leg("RJ", null));
		blocks.fillInOut(value);
		assertThat(value.get()).isEqualTo(new Leg("RJ", FILLED));
	}
}
