package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlType;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A block that reaches into an output's placeholder, with a field, an attribute or an element (#370). Oracle does not
 * carry such a reach back: a RECORD's field written came back {@code null} without a word, an OBJECT's attribute or a
 * collection's element written failed in the database, and one read failed with {@code ORA-17021}. Refused by
 * {@code validate} and by the first call, with the ways that work. What Oracle does carry back still works: the output
 * whole, a method called as a statement of its own, and a field of an element. The detector's cases are in
 * {@code OutputReachTest}; here, each kind once, against the database.
 */
class BlockOutputReachTest extends OracleIntegrationTest {

	record Quote(BigDecimal value, String uf) {
	}

	record Leg(String origin, Quote quote) {
	}

	record Address(String street, Integer num) {
	}

	record WithList(String origin, List<String> names) {
	}

	record Item(Long id, String description, BigDecimal quantity, LocalDate registeredAt) {
	}

	record Named(String name) {
	}

	private static final Leg LEG = new Leg("RJ", new Quote(BigDecimal.ONE, "CE"));

	interface RecordField {
		@PlsqlBlock("begin :value.origin := 'SP'; end;")
		void write(@PlsqlType("FIXTURE_RECORD_NULLS.LEG_T") PlsqlOut<Leg> value);
	}

	interface NestedField {
		@PlsqlBlock("begin\n  :value . quote /* the quote */ . uf := 'MG';\nend;")
		void write(@PlsqlType("FIXTURE_RECORD_NULLS.LEG_T") PlsqlOut<Leg> value);
	}

	interface RowtypeField {
		@PlsqlBlock("begin :value.description := 'd'; end;")
		void write(@PlsqlType("FIXTURE_ITEM%ROWTYPE") PlsqlOut<Item> value);
	}

	interface ObjectAttribute {
		@PlsqlBlock("begin :value.street := 'Main'; end;")
		void write(@PlsqlType("ADDRESS_T") PlsqlOut<Address> value);
	}

	interface Element {
		@PlsqlBlock("begin :names(1) := 'x'; end;")
		void write(@PlsqlType("NAME_LIST_T") PlsqlOut<List<String>> names);
	}

	interface FieldAsOutArgument {
		@PlsqlBlock("begin FIXTURE_OUTPUT_REACH.fill_text(:value.origin); end;")
		void write(@PlsqlType("FIXTURE_RECORD_NULLS.LEG_T") PlsqlOut<Leg> value);
	}

	interface FieldRead {
		@PlsqlBlock("begin if :value.origin = 'RJ' then null; end if; end;")
		void read(@PlsqlType("FIXTURE_RECORD_NULLS.LEG_T") PlsqlOut<Leg> value);
	}

	interface ResultField {
		@PlsqlBlock(value = "begin :result.origin := 'SP'; end;", resultType = "FIXTURE_RECORD_NULLS.LEG_T")
		Leg write();
	}

	/** Refused by {@code validate} and by the first call with the same message, the type's name ahead in validate's. */
	private static <T> String refusedAlike(Class<T> type, Consumer<T> firstCall) {
		PlsqlMappingException validated = catchThrowableOfType(PlsqlMappingException.class,
				() -> PlsqlPackages.validate(PlsqlPackages.create(type, DATA_SOURCE)));
		PlsqlMappingException called = catchThrowableOfType(PlsqlMappingException.class,
				() -> firstCall.accept(PlsqlPackages.create(type, DATA_SOURCE)));
		assertThat(validated).as("validate").isNotNull();
		assertThat(called).as("the first call").isNotNull();
		assertThat(validated.getMessage()).isEqualTo(type.getName() + "." + called.getMessage());
		return called.getMessage();
	}

	@Nested
	@DisplayName("Refused")
	class Refused {

		@Test
		@DisplayName("a RECORD's field written, which came back null without a word")
		void a_record_field() {
			assertThat(refusedAlike(RecordField.class, r -> r.write(PlsqlOut.of(LEG))))
					.isEqualTo("write(PlsqlOut): parameter value is a PlsqlOut, and the block reaches into it with"
							+ " :value.origin, which Oracle does not carry back: a field or an element of a placeholder,"
							+ " written, comes back null or fails with ORA-06530 or ORA-06531, and read, fails with"
							+ " ORA-17021. Assign it whole, as in :value := type(...), or hand :value to a routine that"
							+ " fills it, as in pkg.fill(:value)");
		}

		@Test
		@DisplayName("a field of a field, spaced and with a comment, shown without them")
		void a_nested_field() {
			assertThat(refusedAlike(NestedField.class, r -> r.write(PlsqlOut.of(LEG))))
					.contains("reaches into it with :value.quote.uf, which");
		}

		@Test
		@DisplayName("a table's %ROWTYPE field written")
		void a_rowtype_field() {
			assertThat(refusedAlike(RowtypeField.class,
					r -> r.write(PlsqlOut.of(new Item(1L, "a", BigDecimal.TEN, null)))))
					.contains("reaches into it with :value.description, which");
		}

		@Test
		@DisplayName("an OBJECT's attribute written, which failed with ORA-06530")
		void an_object_attribute() {
			assertThat(refusedAlike(ObjectAttribute.class, r -> r.write(PlsqlOut.of(new Address("Old", 1)))))
					.contains("reaches into it with :value.street, which");
		}

		@Test
		@DisplayName("a collection's element written, which failed with ORA-06531")
		void an_element() {
			assertThat(refusedAlike(Element.class, r -> r.write(PlsqlOut.of(new ArrayList<>(List.of("a"))))))
					.contains("parameter names is a PlsqlOut, and the block reaches into it with :names(1), which");
		}

		@Test
		@DisplayName("a field handed to a routine's OUT argument, which came back null without a word")
		void a_field_as_an_out_argument() {
			assertThat(refusedAlike(FieldAsOutArgument.class, r -> r.write(PlsqlOut.of(LEG))))
					.contains("reaches into it with :value.origin, which");
		}

		@Test
		@DisplayName("a field read, which failed with ORA-17021")
		void a_field_read() {
			assertThat(refusedAlike(FieldRead.class, r -> r.read(PlsqlOut.of(LEG))))
					.contains("reaches into it with :value.origin, which");
		}

		@Test
		@DisplayName(":result's field written, which came back null without a word")
		void a_result_field() {
			assertThat(refusedAlike(ResultField.class, ResultField::write))
					.isEqualTo("write(): :result is the block's output, and the block reaches into it with"
							+ " :result.origin, which Oracle does not carry back: a field or an element of a placeholder,"
							+ " written, comes back null or fails with ORA-06530 or ORA-06531, and read, fails with"
							+ " ORA-17021. Assign it whole, as in :result := type(...), or hand :result to a routine that"
							+ " fills it, as in pkg.fill(:result)");
		}
	}

	interface Works {
		// a local RECORD, not leg_t('SP', null), a qualified expression, which PL/SQL has from 18c on
		@PlsqlBlock("declare v FIXTURE_RECORD_NULLS.leg_t; begin v.origin := 'SP'; :value := v; end;")
		void whole(@PlsqlType("FIXTURE_RECORD_NULLS.LEG_T") PlsqlOut<Leg> value);

		@PlsqlBlock("begin FIXTURE_RECORD_NULLS.fill_in_out(:value); end;")
		void handed(@PlsqlType("FIXTURE_RECORD_NULLS.LEG_T") PlsqlOut<Leg> value);

		@PlsqlBlock(value = "begin FIXTURE_RECORD_NULLS.fill_out(:result); end;",
				resultType = "FIXTURE_RECORD_NULLS.LEG_T")
		Leg resultHanded();

		@PlsqlBlock("begin :names.extend(2); end;")
		void extend(@PlsqlType("NAME_LIST_T") PlsqlOut<List<String>> names);

		@PlsqlBlock("begin :names.delete(1); end;")
		void delete(@PlsqlType("NAME_LIST_T") PlsqlOut<List<String>> names);

		@PlsqlBlock("begin if 1 = 1 then :names . trim /* one */ ; end if; end;")
		void trim(@PlsqlType("NAME_LIST_T") PlsqlOut<List<String>> names);

		@PlsqlBlock("begin :value.set_name('new'); end;")
		void memberProcedure(@PlsqlType("REACH_NAMED_T") PlsqlOut<Named> value);

		@PlsqlBlock("begin :value.names.extend; end;")
		void methodOfAField(@PlsqlType("FIXTURE_RECORD_NULLS.WITH_LIST_T") PlsqlOut<WithList> value);

		@PlsqlBlock("begin :legs(1).quote.uf := 'MG'; end;")
		void fieldOfARecordElement(@PlsqlType("FIXTURE_RECORD_NULLS.LEG_LIST") PlsqlOut<List<Leg>> legs);

		@PlsqlBlock("begin select 'x' into :addresses(1).street from dual; end;")
		void attributeOfAnObjectElement(@PlsqlType("ADDRESS_LIST_T") PlsqlOut<List<Address>> addresses);

		@PlsqlBlock("begin FIXTURE_OUTPUT_REACH.fill_text(:addresses(1).street); end;")
		void attributeOfAnElementAsAnOutArgument(@PlsqlType("ADDRESS_LIST_T") PlsqlOut<List<Address>> addresses);

		@PlsqlBlock(value = "begin :result := :value.origin || '-' || :value.quote.uf; end;")
		String inputRead(@PlsqlType("FIXTURE_RECORD_NULLS.LEG_T") Leg value);
	}

	@Nested
	@DisplayName("What Oracle carries back still works")
	class Allowed {

		private final Works works = PlsqlPackages.create(Works.class, DATA_SOURCE);

		@Test
		@DisplayName("validate accepts each of them")
		void validated() {
			PlsqlPackages.validate(works);
		}

		@Test
		@DisplayName("the output assigned whole")
		void whole() {
			assumePackageTypesBound();
			PlsqlOut<Leg> value = PlsqlOut.of(LEG);
			works.whole(value);
			assertThat(value.get()).isEqualTo(new Leg("SP", new Quote(null, null)));
		}

		@Test
		@DisplayName("the output handed to a routine that fills it, IN OUT")
		void handed() {
			assumePackageTypesBound();
			PlsqlOut<Leg> value = PlsqlOut.of(LEG);
			works.handed(value);
			assertThat(value.get()).isEqualTo(new Leg("RJ", new Quote(BigDecimal.ONE, "SP")));
		}

		@Test
		@DisplayName(":result handed to a routine that fills it, OUT")
		void result_handed() {
			assumePackageTypesBound();
			assertThat(works.resultHanded()).isEqualTo(new Leg("RJ", new Quote(null, "SP")));
		}

		@Test
		@DisplayName("a collection's methods called as statements of their own")
		void collection_methods() {
			PlsqlOut<List<String>> extended = PlsqlOut.of(new ArrayList<>(List.of("a", "b")));
			works.extend(extended);
			PlsqlOut<List<String>> deleted = PlsqlOut.of(new ArrayList<>(List.of("a", "b")));
			works.delete(deleted);
			PlsqlOut<List<String>> trimmed = PlsqlOut.of(new ArrayList<>(List.of("a", "b")));
			works.trim(trimmed);
			assertThat(extended.get()).containsExactly("a", "b", null, null);
			assertThat(deleted.get()).containsExactly("b");
			assertThat(trimmed.get()).containsExactly("a");
		}

		@Test
		@DisplayName("an OBJECT's member procedure, which changes it")
		void member_procedure() {
			PlsqlOut<Named> value = PlsqlOut.of(new Named("old"));
			works.memberProcedure(value);
			assertThat(value.get()).isEqualTo(new Named("new"));
		}

		@Test
		@DisplayName("a method of a field, as a statement of its own")
		void method_of_a_field() {
			assumePackageTypesBound();
			PlsqlOut<WithList> value = PlsqlOut.of(new WithList("RJ", List.of("a")));
			works.methodOfAField(value);
			assertThat(value.get()).isEqualTo(new WithList("RJ", java.util.Arrays.asList("a", null)));
		}

		@Test
		@DisplayName("a field of an element: of a RECORD, of an OBJECT, and as a routine's OUT argument")
		void field_of_an_element() {
			assumePackageTypesBound();
			PlsqlOut<List<Leg>> legs = PlsqlOut.of(new ArrayList<>(List.of(LEG)));
			works.fieldOfARecordElement(legs);
			PlsqlOut<List<Address>> selected = PlsqlOut.of(new ArrayList<>(List.of(new Address("a", 1))));
			works.attributeOfAnObjectElement(selected);
			PlsqlOut<List<Address>> filled = PlsqlOut.of(new ArrayList<>(List.of(new Address("a", 1))));
			works.attributeOfAnElementAsAnOutArgument(filled);
			assertThat(legs.get()).containsExactly(new Leg("RJ", new Quote(BigDecimal.ONE, "MG")));
			assertThat(selected.get()).containsExactly(new Address("x", 1));
			assertThat(filled.get()).containsExactly(new Address("SP", 1));
		}

		@Test
		@DisplayName("an input's fields read, which #370 leaves alone")
		void input_read() {
			assumePackageTypesBound();
			assertThat(works.inputRead(LEG)).isEqualTo("RJ-CE");
		}
	}
}
