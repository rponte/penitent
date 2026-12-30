package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlType;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A package RECORD with a field of a {@code %ROWTYPE} (#349). The dictionary names the field's type
 * {@code TABLE%ROWTYPE}, as it names a collection's element, and the field is read as the table's columns, as the
 * element is. A field of a cursor's {@code %ROWTYPE}, named {@code PACKAGE.CURSOR%ROWTYPE}, is read as the cursor's
 * columns from 18c on (#350); before, as on Oracle 12.2, the dictionary names them {@code ATTR_1}, {@code ATTR_2}, and
 * the field is refused.
 */
class RecordRowtypeFieldTest extends OracleIntegrationTest {

	/** FIXTURE_ITEM%ROWTYPE. */
	record Item(Long id, String description, BigDecimal quantity, LocalDate registeredAt) {
	}

	/** FIXTURE_ROWTYPE_FIELDS.HOLDER_T. */
	record Holder(Item item, String note) {
	}

	/** FIXTURE_ROWTYPE_FIELDS.OUTER_T: a RECORD whose field is a RECORD with a %ROWTYPE field. */
	record Outer(Holder holder, String tag) {
	}

	/** FIXTURE_PARCEL%ROWTYPE: DOUBLE_WEIGHT is virtual, and SECRET, invisible, is not part of it. */
	record Parcel(BigDecimal id, BigDecimal weight, BigDecimal doubleWeight) {
	}

	record ParcelHolder(Parcel parcel, String note) {
	}

	/** ADDRESS_T. */
	record Address(String street, Integer num) {
	}

	/** FIXTURE_BUNDLE%ROWTYPE: an object type, a nested table and a VARRAY as columns. */
	record Bundle(BigDecimal id, Address address, List<String> names, List<BigDecimal> codes) {
	}

	record BundleHolder(Bundle bundle, String note) {
	}

	/** OWNER_ITEM%ROWTYPE, of another schema's table, and OWNER_ITEM_V%ROWTYPE, of a view: ID and DESCRIPTION. */
	record Entry(Long id, String description) {
	}

	record EntryHolder(Entry item, String note) {
	}

	@PlsqlPackage("FIXTURE_ROWTYPE_FIELDS")
	interface RowtypeFields {
		Holder echoHolder(Holder value);

		String descriptionOf(Holder value);

		Holder newHolder(long id);

		void outHolder(PlsqlOut<Holder> value);

		void renamedHolder(PlsqlOut<Holder> value);

		List<Holder> echoHolders(List<Holder> value);

		Outer echoOuter(Outer value);

		ParcelHolder echoParcelHolder(ParcelHolder value);

		BundleHolder echoBundleHolder(BundleHolder value);

		EntryHolder echoOwnerHolder(EntryHolder value);

		EntryHolder echoViewHolder(EntryHolder value);
	}

	/** The cursor's field, apart from {@link RowtypeFields}. */
	@PlsqlPackage("FIXTURE_ROWTYPE_FIELDS")
	interface CursorField {
		EntryHolder echoCursorHolder(EntryHolder value);
	}

	/** A RECORD with a cursor's field that no routine of its package takes or returns. */
	interface CursorFieldOnly {
		@PlsqlBlock("begin :result := :value.note; end;")
		String noteOf(@PlsqlType("FIXTURE_CURSOR_FIELD_ONLY.HOLDER_T") EntryHolder value);
	}

	interface Blocks {
		@PlsqlBlock("begin :result := :value.item.description; end;")
		String descriptionOf(@PlsqlType("FIXTURE_ROWTYPE_FIELDS.HOLDER_T") Holder value);

		@PlsqlBlock(value = "declare l FIXTURE_ROWTYPE_FIELDS.holder_t; begin l.item.id := 3; l.item.description := 'b';"
				+ " l.note := 'n'; :result := l; end;", resultType = "FIXTURE_ROWTYPE_FIELDS.HOLDER_T")
		Holder holder();
	}

	private final RowtypeFields fields = pkg(RowtypeFields.class);

	private static final Item ITEM = new Item(1L, "a", new BigDecimal("2.5"), LocalDate.of(2026, 12, 7));

	private static final Holder HOLDER = new Holder(ITEM, "note");

	@Test
	@DisplayName("a RECORD with a %ROWTYPE field, in and back")
	void in_and_back() {
		assertThat(fields.echoHolder(HOLDER)).isEqualTo(HOLDER);
		assertThat(fields.descriptionOf(HOLDER)).isEqualTo("a/note");
	}

	@Test
	@DisplayName("a RECORD with a %ROWTYPE field, made in PL/SQL and returned")
	void returned() {
		assertThat(fields.newHolder(5)).isEqualTo(new Holder(new Item(5L, "new", null, LocalDate.of(2026, 12, 7)),
				"made"));
	}

	@Test
	@DisplayName("as an OUT and an IN OUT")
	void out_and_in_out() {
		PlsqlOut<Holder> out = new PlsqlOut<>();
		fields.outHolder(out);
		assertThat(out.get()).isEqualTo(new Holder(new Item(7L, "out", null, null), "set"));

		PlsqlOut<Holder> inOut = PlsqlOut.of(HOLDER);
		fields.renamedHolder(inOut);
		assertThat(inOut.get()).isEqualTo(new Holder(new Item(1L, "renamed a", new BigDecimal("2.5"),
				LocalDate.of(2026, 12, 7)), "renamed note"));
	}

	@Test
	@DisplayName("a null %ROWTYPE field goes as a row of NULLs, which is what NULL is for a record in PL/SQL (#368)")
	void a_null_field() {
		Item empty = new Item(null, null, null, null);
		assertThat(fields.echoHolder(new Holder(null, "note"))).isEqualTo(new Holder(empty, "note"));
		assertThat(fields.echoHolder(new Holder(empty, "note"))).isEqualTo(new Holder(empty, "note"));
		assertThat(fields.echoOuter(new Outer(null, "t"))).isEqualTo(new Outer(new Holder(empty, null), "t"));
		assertThat(fields.descriptionOf(new Holder(null, "note"))).isEqualTo("/note");
	}

	@Test
	@DisplayName("in a collection, and in another RECORD")
	void in_a_collection_and_in_another_record() {
		Holder other = new Holder(new Item(2L, "b", null, null), null);
		assertThat(fields.echoHolders(List.of(HOLDER, other))).containsExactly(HOLDER, other);
		assertThat(fields.echoOuter(new Outer(HOLDER, "t"))).isEqualTo(new Outer(HOLDER, "t"));
	}

	@Test
	@DisplayName("of a table with a virtual and an invisible column, as a %ROWTYPE parameter is")
	void virtual_and_invisible_columns() {
		ParcelHolder value = new ParcelHolder(new Parcel(BigDecimal.ONE, BigDecimal.TEN, new BigDecimal("20")), "p");
		assertThat(fields.echoParcelHolder(value)).isEqualTo(value);
	}

	@Test
	@DisplayName("of a table with an object type, a nested table and a VARRAY as columns")
	void object_and_collection_columns() {
		BundleHolder value = new BundleHolder(new Bundle(BigDecimal.ONE, new Address("Main", 7), List.of("a", "b"),
				List.of(BigDecimal.ONE, BigDecimal.TEN)), "b");
		assertThat(fields.echoBundleHolder(value)).isEqualTo(value);
	}

	@Test
	@DisplayName("of another schema's table, and of a view")
	void another_schema_and_a_view() {
		EntryHolder value = new EntryHolder(new Entry(4L, "d"), "e");
		assertThat(fields.echoOwnerHolder(value)).isEqualTo(value);
		assertThat(fields.echoViewHolder(value)).isEqualTo(value);
	}

	@Test
	@DisplayName("of a cursor, sent and read back, on every version (#350)")
	void of_a_cursor() {
		EntryHolder value = new EntryHolder(new Entry(4L, "d"), "e");
		assertThat(pkg(CursorField.class).echoCursorHolder(value)).isEqualTo(value);
		assertThatCode(() -> PlsqlPackages.validate(pkg(CursorField.class))).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("of a cursor, of a RECORD only a block names: from 18c on, taken; before, refused before the call, on"
			+ " 11.2 as a type its dictionary does not describe (#723)")
	void of_a_cursor_only_a_block_names() {
		EntryHolder value = new EntryHolder(new Entry(4L, "d"), "e");
		CursorFieldOnly block = pkg(CursorFieldOnly.class);
		if (DATABASE_MAJOR_VERSION >= 18) {
			assertThat(block.noteOf(value)).isEqualTo("e");
			return;
		}
		// Oracle 11.2 describes a package's types only through its routines' arguments, and no routine takes HOLDER_T
		// (#723); 12.2 describes it, but not its cursor's columns
		String refusal = DATABASE_MAJOR_VERSION < 12
				? "type FIXTURE_CURSOR_FIELD_ONLY.HOLDER_T is not described on Oracle 11.2, whose dictionary describes a"
						+ " package's types only through the arguments of its routines, and no routine of"
						+ " FIXTURE_CURSOR_FIELD_ONLY takes or returns it"
				: "field ITEM of FIXTURE_CURSOR_FIELD_ONLY.HOLDER_T is FIXTURE_CURSOR_FIELD_ONLY.ITEM_IDS%ROWTYPE,"
				+ " a cursor's %ROWTYPE, whose columns this database's dictionary does not name, as before Oracle 19c,"
				+ " nor a routine of its package that takes or returns it: declare the field as a RECORD of the package,"
				+ " with the cursor's columns as its fields, or as a table's or a view's %ROWTYPE";
		assertThatThrownBy(() -> block.noteOf(value)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining(refusal);
		assertThatThrownBy(() -> PlsqlPackages.validate(block)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining(refusal);
	}

	@Test
	@DisplayName("in a block, as a parameter and as the result")
	void in_a_block() {
		assumePackageTypesBound();
		Blocks blocks = pkg(Blocks.class);
		assertThat(blocks.descriptionOf(HOLDER)).isEqualTo("a");
		assertThat(blocks.holder()).isEqualTo(new Holder(new Item(3L, "b", null, null), "n"));
	}

	@Test
	@DisplayName("and validate takes them")
	void validate() {
		assertThatCode(() -> PlsqlPackages.validate(fields)).doesNotThrowAnyException();
		assertThatCode(() -> PlsqlPackages.validate(pkg(Blocks.class))).doesNotThrowAnyException();
	}
}
