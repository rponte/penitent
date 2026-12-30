package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlType;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * {@code @PlsqlType} on a class naming its type as PL/SQL would, through a synonym or with its schema, as the same
 * annotation on a block's parameter already may: the class's name is resolved, not compared as text with the type it
 * is checked against.
 */
class ClassTypeNamedElsewhereTest extends OracleIntegrationTest {

	@PlsqlType("OWNER_ADDRESS_SYN")
	record ThroughSynonym(String street, Integer num) {
	}

	@PlsqlType("PENITENT_IT_CORE_OWNER.OWNER_ADDRESS_T")
	record WithSchema(String street, Integer num) {
	}

	@PlsqlType("BLOCK_PUB_ADDRESS")
	record ThroughPublicSynonym(String street, Integer num) {
	}

	@PlsqlType("BLOCK_CHAIN_ADDRESS")
	record ThroughChainedSynonym(String street, Integer num) {
	}

	@PlsqlType("FIXTURE_OWNER_SYNONYM.OWNER_ENTRY")
	record RecordThroughSynonym(BigDecimal id, String description) {
	}

	@PlsqlType("OWNER_ITEM_SYN%ROWTYPE")
	record RowThroughSynonym(BigDecimal id, String description) {
	}

	@PlsqlType("owner_address_syn")
	record ThroughSynonymInLowerCase(String street, Integer num) {
	}

	@PlsqlType("PENITENT_IT_CORE_OWNER.FIXTURE_OF_OWNER.OWNER_ENTRY")
	record RecordWithSchema(BigDecimal id, String description) {
	}

	@PlsqlType("PENITENT_IT_CORE_OWNER.OWNER_ITEM%ROWTYPE")
	record RowWithSchema(BigDecimal id, String description) {
	}

	@PlsqlType("PENITENT_IT_CORE.\"Mixed_T\"")
	record QuotedWithSchema(BigDecimal id, String name) {
	}

	/** OWNER_WITH_ADDRESS_T, whose ADDRESS is an OWNER_ADDRESS_T its class names through a synonym. */
	record WithNestedThroughSynonym(BigDecimal id, ThroughSynonym address, List<String> names) {
	}

	@PlsqlType("NO_SUCH_T")
	record NoSuchType(String street, Integer num) {
	}

	/** ADDRESS_T, of the session's schema: not the owner's type. */
	@PlsqlType("ADDRESS_T")
	record OtherType(String street, Integer num) {
	}

	interface Blocks {
		@PlsqlBlock("begin :result := :value.street; end;")
		String throughSynonym(ThroughSynonym value);

		@PlsqlBlock("begin :result := :value.street; end;")
		String withSchema(WithSchema value);

		@PlsqlBlock("begin :result := :value.street; end;")
		String throughPublicSynonym(ThroughPublicSynonym value);

		@PlsqlBlock("begin :result := :value.street; end;")
		String throughChainedSynonym(ThroughChainedSynonym value);

		@PlsqlBlock("begin :result := :value.description; end;")
		String recordThroughSynonym(RecordThroughSynonym value);

		@PlsqlBlock("begin :result := :value.description; end;")
		String rowThroughSynonym(RowThroughSynonym value);

		@PlsqlBlock("begin :result := :value.street; end;")
		String inLowerCase(ThroughSynonymInLowerCase value);

		@PlsqlBlock("begin :result := :value.description; end;")
		String recordWithSchema(RecordWithSchema value);

		@PlsqlBlock("begin :result := :value.description; end;")
		String rowWithSchema(RowWithSchema value);

		@PlsqlBlock("begin :result := :value.name; end;")
		String quotedWithSchema(QuotedWithSchema value);

		/** The class decides the type of :result (#312). */
		@PlsqlBlock("begin :result := penitent_it_core_owner.owner_address_t('E', 5); end;")
		ThroughSynonym resultThroughSynonym();

		@PlsqlBlock("begin :result := penitent_it_core_owner.owner_address_t('F', 6); end;")
		WithSchema resultWithSchema();

		/** resultType and the class name the same type, one with its schema, the other through a synonym. */
		@PlsqlBlock(value = "begin :result := penitent_it_core_owner.owner_address_t('G', 7); end;",
				resultType = "PENITENT_IT_CORE_OWNER.OWNER_ADDRESS_T")
		ThroughSynonym resultTypeWithSchemaClassThroughSynonym();

		/** The parameter's annotation names the owner's type through the synonym, the class another type. */
		@PlsqlBlock("begin :result := :value.street; end;")
		String disagrees(@PlsqlType("OWNER_ADDRESS_SYN") OtherType value);
	}

	@PlsqlPackage(value = "FIXTURE_OF_OWNER", schema = "penitent_it_core_owner")
	interface Routines {
		ThroughSynonym echoAddress(ThroughSynonym value);
	}

	@PlsqlPackage(value = "FIXTURE_OF_OWNER", schema = "penitent_it_core_owner")
	interface RoutinesWithSchema {
		WithSchema echoAddress(WithSchema value);
	}

	@PlsqlPackage(value = "FIXTURE_OF_OWNER", schema = "penitent_it_core_owner")
	interface RoutinesOfRecordsAndRows {
		RecordThroughSynonym echoEntry(RecordThroughSynonym value);

		@io.github.rponte.penitent.PlsqlRoutine("ECHO_ENTRY")
		RecordWithSchema echoEntryWithSchema(RecordWithSchema value);

		RowThroughSynonym echoRowtype(RowThroughSynonym value);

		@io.github.rponte.penitent.PlsqlRoutine("ECHO_ROWTYPE")
		RowWithSchema echoRowtypeWithSchema(RowWithSchema value);

		WithNestedThroughSynonym echoNested(WithNestedThroughSynonym value);
	}

	@PlsqlPackage(value = "FIXTURE_OWNER_OUT", schema = "penitent_it_core_owner")
	interface Outs {
		void makeAddress(String street, io.github.rponte.penitent.PlsqlOut<ThroughSynonym> value);

		@io.github.rponte.penitent.PlsqlRoutine("MAKE_ADDRESS")
		void makeAddressWithSchema(String street, io.github.rponte.penitent.PlsqlOut<WithSchema> value);

		void renumber(io.github.rponte.penitent.PlsqlOut<ThroughSynonym> value);

		@io.github.rponte.penitent.PlsqlRoutine("RENUMBER")
		void renumberWithSchema(io.github.rponte.penitent.PlsqlOut<WithSchema> value);
	}

	@PlsqlPackage(value = "FIXTURE_OF_OWNER", schema = "penitent_it_core_owner")
	interface RoutinesOfNoSuchType {
		NoSuchType echoAddress(NoSuchType value);
	}

	@PlsqlPackage(value = "FIXTURE_OF_OWNER", schema = "penitent_it_core_owner")
	interface RoutinesOfOtherType {
		OtherType echoAddress(OtherType value);
	}

	@Test
	@DisplayName("a block's parameter: the class names its type through a synonym, with its schema, a public synonym,"
			+ " a chain of them, a package's synonym and a table's")
	void block_parameter() {
		assumePackageTypesBound();
		Blocks blocks = pkg(Blocks.class);

		assertThat(blocks.throughSynonym(new ThroughSynonym("A", 1))).isEqualTo("A");
		assertThat(blocks.withSchema(new WithSchema("B", 2))).isEqualTo("B");
		assertThat(blocks.throughPublicSynonym(new ThroughPublicSynonym("C", 3))).isEqualTo("C");
		assertThat(blocks.throughChainedSynonym(new ThroughChainedSynonym("D", 4))).isEqualTo("D");
		assertThat(blocks.recordThroughSynonym(new RecordThroughSynonym(BigDecimal.ONE, "one"))).isEqualTo("one");
		assertThat(blocks.rowThroughSynonym(new RowThroughSynonym(BigDecimal.ONE, "one"))).isEqualTo("one");
	}

	@Test
	@DisplayName("a block's parameter: a name in lower case, a package RECORD and a table with their schema, a quoted name"
			+ " with its schema")
	void block_parameter_more_names() {
		assumePackageTypesBound();
		Blocks blocks = pkg(Blocks.class);

		assertThat(blocks.inLowerCase(new ThroughSynonymInLowerCase("A", 1))).isEqualTo("A");
		assertThat(blocks.recordWithSchema(new RecordWithSchema(BigDecimal.ONE, "one"))).isEqualTo("one");
		assertThat(blocks.rowWithSchema(new RowWithSchema(BigDecimal.ONE, "one"))).isEqualTo("one");
		assertThat(blocks.quotedWithSchema(new QuotedWithSchema(BigDecimal.ONE, "one"))).isEqualTo("one");
	}

	@Test
	@DisplayName("a block's :result typed by its class (#312), through a synonym or with its schema, with or without"
			+ " resultType")
	void block_result() {
		Blocks blocks = pkg(Blocks.class);

		assertThat(blocks.resultThroughSynonym()).isEqualTo(new ThroughSynonym("E", 5));
		assertThat(blocks.resultWithSchema()).isEqualTo(new WithSchema("F", 6));
		assertThat(blocks.resultTypeWithSchemaClassThroughSynonym()).isEqualTo(new ThroughSynonym("G", 7));
	}

	@Test
	@DisplayName("a routine: a package RECORD and a table's row, through a synonym and with their schema, and a nested"
			+ " type whose class names it through a synonym")
	void routine_records_rows_and_nested() {
		RoutinesOfRecordsAndRows routines = pkg(RoutinesOfRecordsAndRows.class);

		assertThat(routines.echoEntry(new RecordThroughSynonym(BigDecimal.ONE, "one")))
				.isEqualTo(new RecordThroughSynonym(BigDecimal.ONE, "one"));
		assertThat(routines.echoEntryWithSchema(new RecordWithSchema(BigDecimal.TEN, "ten")))
				.isEqualTo(new RecordWithSchema(BigDecimal.TEN, "ten"));
		assertThat(routines.echoRowtype(new RowThroughSynonym(BigDecimal.ONE, "one")))
				.isEqualTo(new RowThroughSynonym(BigDecimal.ONE, "one"));
		assertThat(routines.echoRowtypeWithSchema(new RowWithSchema(BigDecimal.TEN, "ten")))
				.isEqualTo(new RowWithSchema(BigDecimal.TEN, "ten"));
		WithNestedThroughSynonym nested = new WithNestedThroughSynonym(BigDecimal.ONE, new ThroughSynonym("A", 1),
				List.of("x"));
		assertThat(routines.echoNested(nested)).isEqualTo(nested);
	}

	@Test
	@DisplayName("a routine's OUT and IN OUT: the class names the dictionary's type through a synonym, and with its"
			+ " schema")
	void routine_out_and_in_out() {
		Outs outs = pkg(Outs.class);
		io.github.rponte.penitent.PlsqlOut<ThroughSynonym> made = new io.github.rponte.penitent.PlsqlOut<>();
		io.github.rponte.penitent.PlsqlOut<WithSchema> madeWithSchema = new io.github.rponte.penitent.PlsqlOut<>();
		io.github.rponte.penitent.PlsqlOut<ThroughSynonym> renumbered =
				io.github.rponte.penitent.PlsqlOut.of(new ThroughSynonym("A", 1));
		io.github.rponte.penitent.PlsqlOut<WithSchema> renumberedWithSchema =
				io.github.rponte.penitent.PlsqlOut.of(new WithSchema("B", 5));

		outs.makeAddress("A", made);
		outs.makeAddressWithSchema("B", madeWithSchema);
		outs.renumber(renumbered);
		outs.renumberWithSchema(renumberedWithSchema);

		assertThat(made.get()).isEqualTo(new ThroughSynonym("A", 1));
		assertThat(madeWithSchema.get()).isEqualTo(new WithSchema("B", 1));
		assertThat(renumbered.get()).isEqualTo(new ThroughSynonym("A", 2));
		assertThat(renumberedWithSchema.get()).isEqualTo(new WithSchema("B", 6));
	}

	@Test
	@DisplayName("a class naming a type that does not exist is refused, saying so")
	void no_such_type() {
		assertThatThrownBy(() -> pkg(RoutinesOfNoSuchType.class).echoAddress(new NoSuchType("A", 1)))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("@PlsqlType(\"NO_SUCH_T\"), which names no type that exists")
				.hasMessageContaining("PENITENT_IT_CORE_OWNER.OWNER_ADDRESS_T");
	}

	@Test
	@DisplayName("a block's parameter whose class names another type than the parameter is still refused")
	void block_parameter_disagrees() {
		assertThatThrownBy(() -> pkg(Blocks.class).disagrees(new OtherType("A", 1)))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("ADDRESS_T")
				.hasMessageContaining("OWNER_ADDRESS_T");
	}

	@Test
	@DisplayName("a routine's parameter and return value: the class names the dictionary's type through a synonym")
	void routine_through_synonym() {
		assertThat(pkg(Routines.class).echoAddress(new ThroughSynonym("A", 1))).isEqualTo(new ThroughSynonym("A", 1));
	}

	@Test
	@DisplayName("and with its schema")
	void routine_with_schema() {
		assertThat(pkg(RoutinesWithSchema.class).echoAddress(new WithSchema("B", 2))).isEqualTo(new WithSchema("B", 2));
	}

	@Test
	@DisplayName("a routine whose class names another type than the dictionary's is still refused")
	void routine_disagrees() {
		assertThatThrownBy(() -> pkg(RoutinesOfOtherType.class).echoAddress(new OtherType("A", 1)))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("which names PENITENT_IT_CORE.ADDRESS_T")
				.hasMessageContaining("but it is bound here to PENITENT_IT_CORE_OWNER.OWNER_ADDRESS_T");
	}
}
