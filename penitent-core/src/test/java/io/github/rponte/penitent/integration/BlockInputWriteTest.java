package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.math.BigDecimal;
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
 * A block that writes into an input's placeholder (#372). An input is bound {@code IN} only, and each occurrence is a
 * bind of its own: an assignment, an {@code INTO} target and a {@code USING OUT} bind reached neither the caller nor a
 * later read, without a word, and a field or an element written failed in the database. Refused by {@code validate}
 * and by the first call. An input handed to a routine, which it may only feed, still works. The detector's cases are
 * in {@code InputWriteTest}; here, each kind once, against the database.
 */
class BlockInputWriteTest extends OracleIntegrationTest {

	record Quote(BigDecimal value, String uf) {
	}

	record Leg(String origin, Quote quote) {
	}

	record Named(String name) {
	}

	interface Assigned {
		@PlsqlBlock("begin :x := :x + 1; :result := :x; end;")
		Integer next(Integer x);
	}

	interface SelectedInto {
		@PlsqlBlock("begin select count(*) into :x from dual; :result := :x; end;")
		Integer count(Integer x);
	}

	interface FetchedInto {
		@PlsqlBlock("declare c sys_refcursor; begin open c for select 5 from dual; fetch c into :x; close c; end;")
		void fetch(Integer x);
	}

	interface ReturnedInto {
		@PlsqlBlock("begin delete from fixture_item where id = -1 returning id into :x; end;")
		void delete(Long x);
	}

	interface BoundOut {
		@PlsqlBlock("begin execute immediate 'begin :a := 5; end;' using out :x; end;")
		void bind(Integer x);
	}

	interface FieldAssigned {
		@PlsqlBlock("begin :value . origin := 'SP'; :result := FIXTURE_RECORD_NULLS.seen(:value); end;")
		String write(@PlsqlType("FIXTURE_RECORD_NULLS.LEG_T") Leg value);
	}

	interface ElementSelectedInto {
		@PlsqlBlock("begin select 'z' into :names(1) from dual; end;")
		void write(@PlsqlType("NAME_LIST_T") List<String> names);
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
		@DisplayName("an input assigned, which a later read saw unchanged")
		void assigned() {
			assertThat(refusedAlike(Assigned.class, a -> a.next(1)))
					.isEqualTo("next(Integer): parameter x is an input, and the block writes into it with :x :=, which"
							+ " goes nowhere: an input is bound IN only, and each :x is a bind of its own, so neither the"
							+ " caller nor a later :x sees what the block wrote. Declare it a PlsqlOut if the value should"
							+ " come back, or write into a variable of the block, as in declare v number := :x; begin"
							+ " v := v + 1; ... end;");
		}

		@Test
		@DisplayName("an input as a SELECT's INTO target")
		void selected_into() {
			assertThat(refusedAlike(SelectedInto.class, s -> s.count(1))).contains("writes into it with into :x, which");
		}

		@Test
		@DisplayName("an input as a FETCH's INTO target")
		void fetched_into() {
			assertThat(refusedAlike(FetchedInto.class, f -> f.fetch(1))).contains("writes into it with into :x, which");
		}

		@Test
		@DisplayName("an input as a RETURNING's INTO target")
		void returned_into() {
			assertThat(refusedAlike(ReturnedInto.class, r -> r.delete(1L))).contains("writes into it with into :x, which");
		}

		@Test
		@DisplayName("an input as an OUT bind of EXECUTE IMMEDIATE")
		void bound_out() {
			assertThat(refusedAlike(BoundOut.class, b -> b.bind(1))).contains("writes into it with out :x, which");
		}

		@Test
		@DisplayName("a RECORD input's field assigned, spaced, shown without the blanks")
		void field_assigned() {
			assertThat(refusedAlike(FieldAssigned.class,
					f -> f.write(new Leg("RJ", new Quote(BigDecimal.ONE, "CE")))))
					.contains("parameter value is an input, and the block writes into it with :value.origin :=, which");
		}

		@Test
		@DisplayName("a collection input's element as an INTO target, which failed with ORA-06531")
		void element_selected_into() {
			assertThat(refusedAlike(ElementSelectedInto.class, e -> e.write(List.of("a"))))
					.contains("parameter names is an input, and the block writes into it with into :names(1), which");
		}
	}

	interface Works {
		@PlsqlBlock("declare v number := :x; begin v := v + 1; :result := v; end;")
		Integer inAVariable(Integer x);

		@PlsqlBlock("begin FIXTURE_INPUT_WRITE.seen(:x, :result); end;")
		Integer fedToAnInOut(Integer x);

		@PlsqlBlock("begin execute immediate 'begin FIXTURE_INPUT_WRITE.seen(:a, :b); end;' using in out :x, out :seen; end;")
		void fedToADynamicInOut(Integer x, PlsqlOut<Integer> seen);

		@PlsqlBlock("begin select count(*) into :result from table(:names) where column_value = :name; end;")
		Integer readInAnInto(@PlsqlType("NAME_LIST_T") List<String> names, String name);

		@PlsqlBlock("begin :v.set_name('new'); :result := 'called'; end;")
		String memberProcedure(@PlsqlType("REACH_NAMED_T") Named v);
	}

	@Nested
	@DisplayName("What does not write into an input still works")
	class Allowed {

		private final Works works = PlsqlPackages.create(Works.class, DATA_SOURCE);

		@Test
		@DisplayName("validate accepts each of them")
		void validated() {
			PlsqlPackages.validate(works);
		}

		@Test
		@DisplayName("a variable of the block, given the input, written instead")
		void in_a_variable() {
			assertThat(works.inAVariable(1)).isEqualTo(2);
		}

		@Test
		@DisplayName("an input that feeds a routine's IN OUT")
		void fed_to_an_in_out() {
			assertThat(works.fedToAnInOut(1)).isEqualTo(1);
		}

		@Test
		@DisplayName("an input that feeds an IN OUT bind of EXECUTE IMMEDIATE, and an output as its OUT bind")
		void fed_to_a_dynamic_in_out() {
			PlsqlOut<Integer> seen = new PlsqlOut<>();
			works.fedToADynamicInOut(1, seen);
			assertThat(seen.get()).isEqualTo(1);
		}

		@Test
		@DisplayName("inputs read in a statement with INTO, an output its target")
		void read_in_an_into() {
			assertThat(works.readInAnInto(List.of("a", "b", "a"), "a")).isEqualTo(2);
		}

		@Test
		@DisplayName("a member procedure called on an input, which may act beyond it")
		void member_procedure() {
			assertThat(works.memberProcedure(new Named("old"))).isEqualTo("called");
		}
	}
}
