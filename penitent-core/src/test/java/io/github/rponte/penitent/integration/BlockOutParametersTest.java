package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.function.Consumer;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlBoolean;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlParam;
import io.github.rponte.penitent.PlsqlTransient;
import io.github.rponte.penitent.convert.PlsqlConvert;
import io.github.rponte.penitent.integration.ConvertersTest.TaxId;
import io.github.rponte.penitent.integration.ConvertersTest.TaxIdConverter;
import io.github.rponte.penitent.PlsqlType;
import io.github.rponte.penitent.exception.PlsqlRoutineRaisedException;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A {@code PlsqlOut} on a {@code @PlsqlBlock} method (#356): an output of the block, at the single bind position of its
 * placeholder, registered as {@code OUT}, and set there as well when it holds a value, which makes it {@code IN OUT}.
 * It goes with {@code :result} or alone, in a void method, with every type a block already reads into {@code :result}.
 * Its placeholder is used once: each occurrence is its own bind, and the driver cannot bind one name twice
 * ({@code ORA-17135}), so a repetition is refused, alike by {@code validate} and before the first call. A call that fails
 * leaves the value as it was: the driver cannot read an output after the error.
 */
class BlockOutParametersTest extends OracleIntegrationTest {

	record Address(String street, Integer num) {
	}

	@PlsqlType("ADDRESS_T")
	record TypedAddress(String street, Integer num) {
	}

	record Entry(Long id, String description) {
	}

	record Item(Long id, String description, BigDecimal quantity, LocalDate registeredAt) {
	}

	interface Outputs {
		@PlsqlBlock("begin :total := :a + :b; end;")
		void plus(int a, int b, PlsqlOut<Integer> total);

		@PlsqlBlock("begin fixture_out.twice(:value); end;")
		void twice(PlsqlOut<Integer> value);

		@PlsqlBlock("begin :doubled := :a * 2; :result := 'done'; end;")
		String doubleAndReturn(int a, PlsqlOut<Integer> doubled);

		@PlsqlBlock("begin :text := 'x' || :input; :doubled := :input * 2; fixture_out.twice(:accumulated); end;")
		void several(int input, PlsqlOut<Integer> doubled, PlsqlOut<String> text, PlsqlOut<Integer> accumulated);

		@PlsqlBlock("begin :value := null; end;")
		void outNull(PlsqlOut<Integer> value);

		@PlsqlBlock("begin :value := date '2026-12-06'; end;")
		void outDate(PlsqlOut<LocalDate> value);

		@PlsqlBlock("begin :value := 1.5; end;")
		void outDecimal(PlsqlOut<BigDecimal> value);

		@PlsqlBlock("begin fixture_out.invert_boolean(:value); end;")
		void invertBoolean(PlsqlOut<Boolean> value);

		@PlsqlBlock("begin :value := 'S'; end;")
		void flag(@PlsqlBoolean(trueValue = "S", falseValue = "N") PlsqlOut<Boolean> value);

		@PlsqlBlock("begin fixture_out.change_object(:address); end;")
		void changeObject(@PlsqlType("ADDRESS_T") PlsqlOut<Address> address);

		@PlsqlBlock("begin fixture_out.change_object(:address); end;")
		void changeObjectTypedByClass(PlsqlOut<TypedAddress> address);

		@PlsqlBlock("begin fixture_out.change_record(:entry); end;")
		void changeRecord(@PlsqlType("FIXTURE_OUT.ENTRY") PlsqlOut<Entry> entry);

		@PlsqlBlock("begin fixture_out.out_rowtype(:item); end;")
		void outRowtype(@PlsqlType("FIXTURE_ITEM%ROWTYPE") PlsqlOut<Item> item);

		@PlsqlBlock("begin fixture_out.change_names(:names); end;")
		void changeNames(@PlsqlType("NAME_LIST_T") PlsqlOut<List<String>> names);

		@PlsqlBlock("begin fixture_out.out_names_pkg(:names); end;")
		void outPackageNames(@PlsqlType("FIXTURE_OUT.PKG_NAME_LIST") PlsqlOut<List<String>> names);

		@PlsqlBlock("begin fixture_index_by.out_numbers(:numbers); end;")
		void outIndexBy(@PlsqlType("FIXTURE_INDEX_BY.NUMBERS") PlsqlOut<List<BigDecimal>> numbers);

		@PlsqlBlock("begin fixture_out.out_cursor(:rows); end;")
		void cursorByType(@PlsqlType("SYS_REFCURSOR") PlsqlOut<List<Address>> rows);

		@PlsqlBlock("begin open :rows for select 'Street C' street, 3 num from dual; end;")
		void cursorOpened(PlsqlOut<List<Address>> rows);

		@PlsqlBlock("begin open :rows for select 'Street C' street, 3 num from dual; :result := 1; end;")
		int cursorAndResult(PlsqlOut<List<Address>> rows);

		@PlsqlBlock("begin :value := 99; raise_application_error(-20200, 'failed after assigning'); end;")
		void assignAndFail(PlsqlOut<Integer> value);

		@PlsqlBlock("begin fixture_out.assign_and_fail(:value); end;")
		void routineAssignsAndFails(PlsqlOut<Integer> value);

		@PlsqlBlock("begin :renamed := 7; end;")
		void named(@PlsqlParam("renamed") PlsqlOut<Integer> value);

		@PlsqlBlock("begin fixture_out.invert_sn(:flag); end;")
		void invertFlag(@PlsqlBoolean(trueValue = "S", falseValue = "N") PlsqlOut<Boolean> flag);

		@PlsqlBlock("begin fixture_out.invert_sn(:id); end;")
		void invertConverted(@PlsqlConvert(TaxIdConverter.class) PlsqlOut<TaxId> id);

		@PlsqlBlock("begin :id := ' 123 '; end;")
		void outConverted(@PlsqlConvert(TaxIdConverter.class) PlsqlOut<TaxId> id);
	}

	/** Each one leaves its output NULL, or as PL/SQL starts it when nothing assigns it. */
	interface Nulls {
		@PlsqlBlock("begin :names := null; end;")
		void nullCollection(@PlsqlType("NAME_LIST_T") PlsqlOut<List<String>> names);

		@PlsqlBlock("begin :names := name_list_t(); end;")
		void emptyCollection(@PlsqlType("NAME_LIST_T") PlsqlOut<List<String>> names);

		@PlsqlBlock("begin :address := null; end;")
		void nullObject(@PlsqlType("ADDRESS_T") PlsqlOut<Address> address);

		@PlsqlBlock("begin if 1 = 0 then open :rows for select 'a' street, 1 num from dual; end if; end;")
		void cursorNotOpened(PlsqlOut<List<Address>> rows);

		@PlsqlBlock("begin if 1 = 0 then fixture_out.out_record(:entry); end if; end;")
		void recordNotAssigned(@PlsqlType("FIXTURE_OUT.ENTRY") PlsqlOut<Entry> entry);

		@PlsqlBlock("begin fixture_out.out_record(:entry); end;")
		void recordAssigned(@PlsqlType("FIXTURE_OUT.ENTRY") PlsqlOut<Entry> entry);

		@PlsqlBlock("begin if 1 = 0 then fixture_index_by.out_numbers(:numbers); end if; end;")
		void indexByNotAssigned(@PlsqlType("FIXTURE_INDEX_BY.NUMBERS") PlsqlOut<List<BigDecimal>> numbers);

		@PlsqlBlock("begin fixture_out.twice(:value); end;")
		void twice(PlsqlOut<Integer> value);
	}

	private final Outputs outputs = PlsqlPackages.create(Outputs.class, DATA_SOURCE);

	@Test
	@DisplayName("validate accepts every output a block can have")
	void validate() {
		assertThatCode(() -> PlsqlPackages.validate(outputs)).doesNotThrowAnyException();
	}

	@Nested
	@DisplayName("OUT and IN OUT")
	class Directions {

		@Test
		@DisplayName("an OUT: the block assigns it")
		void out() {
			PlsqlOut<Integer> total = new PlsqlOut<>();
			outputs.plus(1, 2, total);
			assertThat(total.get()).isEqualTo(3);
		}

		@Test
		@DisplayName("an IN OUT: its value goes in at the same position, and what the routine leaves comes back")
		void in_out() {
			PlsqlOut<Integer> value = PlsqlOut.of(21);
			outputs.twice(value);
			assertThat(value.get()).isEqualTo(42);
		}

		@Test
		@DisplayName("an empty PlsqlOut reaches the routine's IN OUT as NULL")
		void in_out_empty() {
			PlsqlOut<Integer> value = new PlsqlOut<>();
			outputs.twice(value);
			assertThat(value.get()).isNull();
			assertThat(value.isPresent()).isFalse();
		}

		@Test
		@DisplayName("with :result: each at its own position")
		void with_result() {
			PlsqlOut<Integer> doubled = new PlsqlOut<>();
			assertThat(outputs.doubleAndReturn(5, doubled)).isEqualTo("done");
			assertThat(doubled.get()).isEqualTo(10);
		}

		@Test
		@DisplayName("several outputs, an IN parameter used twice among them")
		void several() {
			PlsqlOut<Integer> doubled = new PlsqlOut<>();
			PlsqlOut<String> text = new PlsqlOut<>();
			PlsqlOut<Integer> accumulated = PlsqlOut.of(4);
			outputs.several(3, doubled, text, accumulated);
			assertThat(doubled.get()).isEqualTo(6);
			assertThat(text.get()).isEqualTo("x3");
			assertThat(accumulated.get()).isEqualTo(8);
		}

		@Test
		@DisplayName("NULL replaces the value it held")
		void out_null() {
			PlsqlOut<Integer> value = PlsqlOut.of(5);
			outputs.outNull(value);
			assertThat(value.get()).isNull();
		}

		@Test
		@DisplayName("named by @PlsqlParam")
		void named() {
			PlsqlOut<Integer> value = new PlsqlOut<>();
			outputs.named(value);
			assertThat(value.get()).isEqualTo(7);
		}
	}

	@Nested
	@DisplayName("Types")
	class Types {

		@Test
		@DisplayName("a date and a decimal")
		void scalars() {
			PlsqlOut<LocalDate> date = new PlsqlOut<>();
			PlsqlOut<BigDecimal> decimal = new PlsqlOut<>();
			outputs.outDate(date);
			outputs.outDecimal(decimal);
			assertThat(date.get()).isEqualTo(LocalDate.of(2026, 12, 6));
			assertThat(decimal.get()).isEqualByComparingTo("1.5");
		}

		@Test
		@DisplayName("a PL/SQL BOOLEAN, IN OUT")
		void plsql_boolean() {
			assumePlsqlBooleanBound();
			PlsqlOut<Boolean> value = PlsqlOut.of(true);
			outputs.invertBoolean(value);
			assertThat(value.get()).isFalse();
		}

		@Test
		@DisplayName("a flag by the literals of @PlsqlBoolean")
		void flag() {
			PlsqlOut<Boolean> value = new PlsqlOut<>();
			outputs.flag(value);
			assertThat(value.get()).isTrue();
		}

		@Test
		@DisplayName("a flag by the literals of @PlsqlBoolean, IN OUT: sent as S and read back as N")
		void flag_in_out() {
			PlsqlOut<Boolean> value = PlsqlOut.of(true);
			outputs.invertFlag(value);
			assertThat(value.get()).isFalse();
		}

		@Test
		@DisplayName("a converter, both ways: OUT and IN OUT")
		void converter() {
			PlsqlOut<TaxId> out = new PlsqlOut<>();
			outputs.outConverted(out);
			assertThat(out.get()).isEqualTo(new TaxId("123"));

			PlsqlOut<TaxId> inOut = PlsqlOut.of(new TaxId("S"));
			outputs.invertConverted(inOut);
			assertThat(inOut.get()).isEqualTo(new TaxId("N"));
		}

		@Test
		@DisplayName("an OBJECT, IN OUT, typed on the parameter and on its class")
		void object() {
			PlsqlOut<Address> address = PlsqlOut.of(new Address("Main", 10));
			outputs.changeObject(address);
			assertThat(address.get()).isNotNull();
			assertThat(address.get().street()).isEqualTo("Main");

			PlsqlOut<TypedAddress> typed = PlsqlOut.of(new TypedAddress("Main", 10));
			outputs.changeObjectTypedByClass(typed);
			assertThat(typed.get().street()).isEqualTo("Main");
		}

		@Test
		@DisplayName("a package RECORD, IN OUT")
		void record() {
			assumePackageTypesBound();
			PlsqlOut<Entry> entry = PlsqlOut.of(new Entry(1L, "one"));
			outputs.changeRecord(entry);
			assertThat(entry.get()).isEqualTo(new Entry(2L, "one"));
		}

		@Test
		@DisplayName("a %ROWTYPE, OUT")
		void rowtype() {
			assumePackageTypesBound();
			PlsqlOut<Item> item = new PlsqlOut<>();
			outputs.outRowtype(item);
			assertThat(item.get().id()).isEqualTo(1L);
			assertThat(item.get().description()).isEqualTo("one");
		}

		@Test
		@DisplayName("a schema collection, IN OUT, and a package one, OUT")
		void collections() {
			assumePackageTypesBound();
			PlsqlOut<List<String>> names = PlsqlOut.of(List.of("a"));
			outputs.changeNames(names);
			assertThat(names.get()).isNotNull();

			PlsqlOut<List<String>> packaged = new PlsqlOut<>();
			outputs.outPackageNames(packaged);
			assertThat(packaged.get()).isNotNull();
		}

		@Test
		@DisplayName("an INDEX BY, OUT")
		void index_by() {
			assumePackageTypesBound();
			PlsqlOut<List<BigDecimal>> numbers = new PlsqlOut<>();
			outputs.outIndexBy(numbers);
			assertThat(numbers.get()).containsExactly(new BigDecimal(7));
		}

		@Test
		@DisplayName("a cursor, named by @PlsqlType(\"SYS_REFCURSOR\") or opened with OPEN :name FOR")
		void cursor() {
			PlsqlOut<List<Address>> byType = new PlsqlOut<>();
			outputs.cursorByType(byType);
			assertThat(byType.get()).containsExactly(new Address("Street A", 1), new Address("Street B", 2));

			PlsqlOut<List<Address>> opened = new PlsqlOut<>();
			outputs.cursorOpened(opened);
			assertThat(opened.get()).containsExactly(new Address("Street C", 3));

			PlsqlOut<List<Address>> withResult = new PlsqlOut<>();
			assertThat(outputs.cursorAndResult(withResult)).isEqualTo(1);
			assertThat(withResult.get()).containsExactly(new Address("Street C", 3));
		}
	}

	@Nested
	@DisplayName("NULL")
	class Null {

		private final Nulls nulls = PlsqlPackages.create(Nulls.class, DATA_SOURCE);

		@Test
		@DisplayName("a NULL collection is null, an empty one an empty list")
		void collection() {
			PlsqlOut<List<String>> none = PlsqlOut.of(List.of("before"));
			nulls.nullCollection(none);
			assertThat(none.get()).isNull();

			PlsqlOut<List<String>> empty = new PlsqlOut<>();
			nulls.emptyCollection(empty);
			assertThat(empty.get()).isEmpty();
			assertThat(empty.isPresent()).isTrue();
		}

		@Test
		@DisplayName("a NULL OBJECT is null")
		void object() {
			PlsqlOut<Address> address = PlsqlOut.of(new Address("before", 1));
			nulls.nullObject(address);
			assertThat(address.get()).isNull();
		}

		@Test
		@DisplayName("a cursor the block does not open is an empty list")
		void cursor_not_opened() {
			PlsqlOut<List<Address>> rows = new PlsqlOut<>();
			nulls.cursorNotOpened(rows);
			assertThat(rows.get()).isEmpty();
		}

		@Test
		@DisplayName("a RECORD placeholder the block never hands to anything is null: no PL/SQL variable stands behind it;"
				+ " one a routine assigns comes back with its values")
		void record() {
			assumePackageTypesBound();
			PlsqlOut<Entry> none = PlsqlOut.of(new Entry(9L, "before"));
			nulls.recordNotAssigned(none);
			assertThat(none.get()).isNull();

			PlsqlOut<Entry> assigned = new PlsqlOut<>();
			nulls.recordAssigned(assigned);
			assertThat(assigned.get()).isEqualTo(new Entry(1L, "one"));
		}

		@Test
		@DisplayName("an INDEX BY nothing assigns is an empty list: Oracle never makes it NULL")
		void index_by_not_assigned() {
			assumePackageTypesBound();
			PlsqlOut<List<BigDecimal>> numbers = new PlsqlOut<>();
			nulls.indexByNotAssigned(numbers);
			assertThat(numbers.get()).isEmpty();
		}

		@Test
		@DisplayName("PlsqlOut.of(null) is an empty PlsqlOut: a routine's IN OUT receives NULL")
		void of_null() {
			PlsqlOut<Integer> value = PlsqlOut.of(null);
			nulls.twice(value);
			assertThat(value.get()).isNull();
		}
	}

	@Nested
	@DisplayName("A failed call")
	class Failure {

		@Test
		@DisplayName("leaves the value as it was, after the block assigned it")
		void block_assigns_and_fails() {
			PlsqlOut<Integer> value = PlsqlOut.of(5);
			assertThatThrownBy(() -> outputs.assignAndFail(value)).isInstanceOf(PlsqlRoutineRaisedException.class)
					.hasMessageContaining("ORA-20200");
			assertThat(value.get()).isEqualTo(5);
		}

		@Test
		@DisplayName("leaves the value as it was, after the routine assigned it")
		void routine_assigns_and_fails() {
			PlsqlOut<Integer> value = PlsqlOut.of(5);
			assertThatThrownBy(() -> outputs.routineAssignsAndFails(value)).isInstanceOf(PlsqlRoutineRaisedException.class)
					.hasMessageContaining("ORA-20200");
			assertThat(value.get()).isEqualTo(5);
		}
	}

	interface Repeated {
		@PlsqlBlock("begin :x := :x + 1; end;")
		void increment(PlsqlOut<Integer> x);
	}

	interface RepeatedThrice {
		@PlsqlBlock("begin :x := 1; :y := :x; :x := 2; end;")
		void thrice(PlsqlOut<Integer> x, PlsqlOut<Integer> y);
	}

	interface TransientOut {
		@PlsqlBlock("begin :result := 1; end;")
		int one(@PlsqlTransient PlsqlOut<Integer> unused);
	}

	interface RawOut {
		@SuppressWarnings("rawtypes")
		@PlsqlBlock("begin :value := 1; end;")
		void raw(PlsqlOut value);
	}

	interface UntypedList {
		@PlsqlBlock("begin :names := name_list_t('a'); end;")
		void names(PlsqlOut<List<String>> names);
	}

	interface UntypedComposite {
		@PlsqlBlock("begin :address := address_t('a', 1); end;")
		void address(PlsqlOut<Address> address);
	}

	interface CursorNotList {
		@PlsqlBlock("begin open :rows for select 1 from dual; end;")
		void rows(PlsqlOut<Integer> rows);
	}

	interface CursorWithValue {
		@PlsqlBlock("begin fixture_out.out_cursor(:rows); end;")
		void rows(@PlsqlType("SYS_REFCURSOR") PlsqlOut<List<Address>> rows);
	}

	interface IndexByInOut {
		@PlsqlBlock("begin fixture_index_by.change_numbers(:numbers); end;")
		void change(@PlsqlType("FIXTURE_INDEX_BY.NUMBERS") PlsqlOut<List<BigDecimal>> numbers);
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
		@DisplayName("an output's placeholder used twice, as in :x := :x + 1")
		void repeated() {
			assertThat(refusedAlike(Repeated.class, r -> r.increment(PlsqlOut.of(1))))
					.isEqualTo("increment(PlsqlOut): parameter x is a PlsqlOut, and the block uses :x 2 times; an output"
							+ " takes a single placeholder, since each one is a bind of its own: use :x once, and read the"
							+ " input from another parameter, as in :x := :current + 1");
		}

		@Test
		@DisplayName("an output's placeholder used three times, with another output")
		void repeated_thrice() {
			assertThat(refusedAlike(RepeatedThrice.class, r -> r.thrice(new PlsqlOut<>(), new PlsqlOut<>())))
					.contains("parameter x is a PlsqlOut, and the block uses :x 3 times");
		}

		@Test
		@DisplayName("a PlsqlOut marked @PlsqlTransient")
		void transient_out() {
			assertThat(refusedAlike(TransientOut.class, r -> r.one(new PlsqlOut<>())))
					.contains("parameter unused is @PlsqlTransient, which leaves it out of the block, and a PlsqlOut,"
							+ " which is an output of the block: remove the mark, or the parameter");
		}

		@Test
		@DisplayName("a raw PlsqlOut, which says nothing of what it holds")
		void raw() {
			assertThat(refusedAlike(RawOut.class, r -> r.raw(new PlsqlOut<>())))
					.contains("parameter value is a raw PlsqlOut; declare what it holds, as in PlsqlOut<Integer>");
		}

		@Test
		@DisplayName("a List output without its Oracle type")
		void untyped_list() {
			assertThat(refusedAlike(UntypedList.class, r -> r.names(new PlsqlOut<>())))
					.contains("parameter names is a PlsqlOut<List>; in a block, declare its Oracle type with @PlsqlType,"
							+ " as in @PlsqlType(\"NAME_LIST_T\"), or open it as a cursor with OPEN :names FOR");
		}

		@Test
		@DisplayName("a composite output without its Oracle type")
		void untyped_composite() {
			assertThat(refusedAlike(UntypedComposite.class, r -> r.address(new PlsqlOut<>())))
					.contains("parameter address is a PlsqlOut<Address>, a composite; in a block, declare its Oracle"
							+ " type with @PlsqlType");
		}

		@Test
		@DisplayName("a cursor output that is not a List")
		void cursor_not_list() {
			assertThat(refusedAlike(CursorNotList.class, r -> r.rows(new PlsqlOut<>())))
					.contains("parameter rows is a cursor; declare PlsqlOut<List<T>>, not PlsqlOut<Integer>");
		}

		@Test
		@DisplayName("null in place of the PlsqlOut")
		void null_holder() {
			assertThatThrownBy(() -> outputs.plus(1, 2, null))
					.isInstanceOf(PlsqlMappingException.class)
					.hasMessageContaining("parameter total is a PlsqlOut; pass one, not null");
		}

		@Test
		@DisplayName("a cursor output holding a value: a cursor is read, never sent")
		void cursor_with_value() {
			CursorWithValue proxy = PlsqlPackages.create(CursorWithValue.class, DATA_SOURCE);
			PlsqlOut<List<Address>> rows = PlsqlOut.of(List.of(new Address("x", 1)));
			assertThatThrownBy(() -> proxy.rows(rows))
					.isInstanceOf(PlsqlMappingException.class)
					.hasMessageContaining("parameter rows is a cursor, which is read and never sent; pass an empty"
							+ " PlsqlOut");
			assertThat(rows.get()).containsExactly(new Address("x", 1));
		}

		@Test
		@DisplayName("an INDEX BY output holding a value: the driver would write it from index 0")
		void index_by_in_out() {
			assumePackageTypesBound();
			IndexByInOut proxy = PlsqlPackages.create(IndexByInOut.class, DATA_SOURCE);
			PlsqlOut<List<BigDecimal>> numbers = PlsqlOut.of(List.of(BigDecimal.ONE));
			assertThatThrownBy(() -> proxy.change(numbers))
					.isInstanceOf(PlsqlMappingException.class)
					.hasMessageContaining("INDEX BY, and the driver would write it starting at index 0, not 1");
			assertThat(numbers.get()).containsExactly(BigDecimal.ONE);
		}
	}
}
