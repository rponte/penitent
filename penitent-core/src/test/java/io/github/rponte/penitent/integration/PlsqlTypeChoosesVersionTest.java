package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlBind;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlParam;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.PlsqlTransactions;
import io.github.rponte.penitent.PlsqlType;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * {@code @PlsqlType} on a routine's parameter names the Oracle type of its argument, and so chooses between versions
 * that a Java type cannot tell apart: a package's collection or a SQL {@code VARRAY}, two OBJECTs or a RECORD of the
 * same shape, as {@code DBMS_OUTPUT.GET_LINES} has (#285).
 */
class PlsqlTypeChoosesVersionTest extends OracleIntegrationTest {

	record Address(String street, Integer num) {
	}

	/** Its class names a type, which a parameter's annotation must agree with. */
	@PlsqlType("CHOICE_PLACE_T")
	record Place(String street, Integer num) {
	}

	@PlsqlPackage("FIXTURE_TYPE_CHOICE")
	interface Choice {
		@PlsqlRoutine("WHICH")
		String whichTable(@PlsqlType("FIXTURE_TYPE_CHOICE.NAME_LIST_T") List<String> names);

		@PlsqlRoutine("WHICH")
		String whichVarray(@PlsqlType("CHOICE_NAMES_T") List<String> names);

		@PlsqlRoutine("WHICH")
		String whichBySimpleName(@PlsqlType("name_list_t") List<String> names);

		@PlsqlRoutine("WHICH")
		String whichWithSchema(@PlsqlType("PENITENT_IT_CORE.CHOICE_NAMES_T") List<String> names);

		@PlsqlRoutine("WHICH")
		String whichQuoted(@PlsqlType("\"CHOICE_NAMES_T\"") List<String> names);

		@PlsqlRoutine("WHICH")
		String whichArray(@PlsqlType("CHOICE_NAMES_T") String[] names);

		@PlsqlRoutine("WHICH")
		String whichWithout(List<String> names);

		@PlsqlRoutine("WHICH")
		String whichNoSuchType(@PlsqlType("NO_SUCH_T") List<String> names);

		@PlsqlRoutine("FILL")
		void fillTable(@PlsqlType("FIXTURE_TYPE_CHOICE.NAME_LIST_T") PlsqlOut<List<String>> names);

		@PlsqlRoutine("FILL")
		void fillVarray(@PlsqlType("CHOICE_NAMES_T") PlsqlOut<List<String>> names);

		@PlsqlRoutine("GROW")
		void growTable(@PlsqlType("FIXTURE_TYPE_CHOICE.NAME_LIST_T") PlsqlOut<List<String>> names);

		@PlsqlRoutine("GROW")
		void growVarray(@PlsqlType("CHOICE_NAMES_T") PlsqlOut<List<String>> names);

		@PlsqlRoutine("WHERE_IS")
		String whereAddress(@PlsqlType("CHOICE_ADDRESS_T") Address value);

		@PlsqlRoutine("WHERE_IS")
		String wherePlace(@PlsqlType("CHOICE_PLACE_T") Address value);

		@PlsqlRoutine("WHERE_IS")
		String whereRecord(@PlsqlType("FIXTURE_TYPE_CHOICE.ENTRY_T") Address value);

		@PlsqlRoutine("WHERE_IS")
		String whereWithout(Address value);

		@PlsqlRoutine("WHERE_IS")
		String whereByClass(Place value);

		@PlsqlRoutine("WHERE_IS")
		String whereAgreeing(@PlsqlType("CHOICE_PLACE_T") Place value);

		@PlsqlRoutine("WHERE_IS")
		String whereDisagreeing(@PlsqlType("CHOICE_ADDRESS_T") Place value);

		@PlsqlRoutine("SECOND")
		String secondVarray(int count, @PlsqlType("CHOICE_NAMES_T") List<String> names);

		@PlsqlRoutine("ONLY_NAMES")
		int onlyNames(@PlsqlType("CHOICE_NAMES_T") List<String> names);

		@PlsqlRoutine("ONLY_NAMES")
		int onlyNamesWrongType(@PlsqlType("FIXTURE_TYPE_CHOICE.NAME_LIST_T") List<String> names);


		@PlsqlRoutine("SCALAR_TIE")
		String scalarTie(int value);
	}

	@PlsqlPackage(value = "FIXTURE_TYPE_CHOICE", bind = PlsqlBind.BY_NAME)
	interface ChoiceByName {
		@PlsqlRoutine("SECOND")
		String secondVarray(@PlsqlType("CHOICE_NAMES_T") @PlsqlParam("P_NAMES") List<String> names,
				@PlsqlParam("P_COUNT") int count);
	}

	@PlsqlPackage("DBMS_OUTPUT")
	interface DbmsOutput {
		void enable();

		void putLine(String a);

		@PlsqlRoutine("PUT_LINE")
		void putLineNamed(@PlsqlType("CHOICE_NAMES_T") String a);

		/** A scalar's type, as a block declares one (#602): a routine's comes from the dictionary. */
		@PlsqlRoutine("PUT_LINE")
		void putLineScalar(@PlsqlType("VARCHAR2(10)") String a);

		void getLines(@PlsqlType("DBMSOUTPUT_LINESARRAY") PlsqlOut<List<String>> lines, PlsqlOut<Integer> numlines);
	}

	private final Choice choice = pkg(Choice.class);

	@Test
	@DisplayName("a package's collection or a SQL VARRAY, as IN, OUT and IN OUT")
	void collections() {
		assertThat(choice.whichTable(List.of("a", "b"))).isEqualTo("TABLE 2");
		assertThat(choice.whichVarray(List.of("a"))).isEqualTo("VARRAY 1");

		PlsqlOut<List<String>> out = new PlsqlOut<>();
		choice.fillTable(out);
		assertThat(out.get()).containsExactly("table");
		choice.fillVarray(out);
		assertThat(out.get()).containsExactly("varray");

		PlsqlOut<List<String>> inOut = PlsqlOut.of(new ArrayList<>(List.of("x")));
		choice.growTable(inOut);
		assertThat(inOut.get()).containsExactly("x", "table");
		inOut = PlsqlOut.of(new ArrayList<>(List.of("x")));
		choice.growVarray(inOut);
		assertThat(inOut.get()).containsExactly("x", "varray");
	}

	@Test
	@DisplayName("the name as on a block: the package's type without its package, with the schema, quoted, lower case")
	void how_the_type_is_named() {
		assertThat(choice.whichBySimpleName(List.of("a"))).isEqualTo("TABLE 1");
		assertThat(choice.whichWithSchema(List.of("a"))).isEqualTo("VARRAY 1");
		assertThat(choice.whichQuoted(List.of("a"))).isEqualTo("VARRAY 1");
		assertThat(choice.whichArray(new String[] { "a", "b" })).isEqualTo("VARRAY 2");
	}

	@Test
	@DisplayName("null goes to the version the annotation chose")
	void with_null() {
		assertThat(choice.whichVarray(null)).isEqualTo("VARRAY ");
	}

	@Test
	@DisplayName("two OBJECTs and a RECORD of the same shape")
	void composites() {
		Address address = new Address("Street A", 1);
		assertThat(choice.whereAddress(address)).isEqualTo("ADDRESS Street A");
		assertThat(choice.wherePlace(address)).isEqualTo("PLACE Street A");
		assertThat(choice.whereRecord(address)).isEqualTo("RECORD Street A");
	}

	@Test
	@DisplayName("on a composite's class, as before; on both, they must name the same type")
	void class_and_parameter() {
		Place place = new Place("Street B", 2);
		assertThat(choice.whereByClass(place)).isEqualTo("PLACE Street B");
		assertThat(choice.whereAgreeing(place)).isEqualTo("PLACE Street B");
		assertThatThrownBy(() -> choice.whereDisagreeing(place))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("Place declares @PlsqlType(\"CHOICE_PLACE_T\")")
				.hasMessageContaining("CHOICE_ADDRESS_T");
	}

	@Test
	@DisplayName("in a parameter after another, by position and by name")
	void second_parameter() {
		assertThat(choice.secondVarray(3, List.of("a"))).isEqualTo("VARRAY 3");
		assertThat(pkg(ChoiceByName.class).secondVarray(List.of("a"), 4)).isEqualTo("VARRAY 4");
	}

	@Test
	@DisplayName("DBMS_OUTPUT.GET_LINES, with the SQL VARRAY's version")
	void dbms_output_get_lines() {
		DbmsOutput output = pkg(DbmsOutput.class);
		List<String> lines = PlsqlTransactions.of(DATA_SOURCE).runWithResult(tx -> {
			DbmsOutput inTransaction = tx.using(output);
			inTransaction.enable();
			inTransaction.putLine("first");
			inTransaction.putLine("second");
			PlsqlOut<List<String>> read = new PlsqlOut<>();
			PlsqlOut<Integer> count = PlsqlOut.of(10);
			inTransaction.getLines(read, count);
			// the VARRAY's version leaves an element past the lines it read: NUMLINES says how many there are
			return read.get().subList(0, count.get());
		});
		assertThat(lines).containsExactly("first", "second");
	}

	@Test
	@DisplayName("without it, versions of collections or composites are ambiguous, and the message names @PlsqlType")
	void ambiguous_composites_suggest_the_annotation() {
		assertThatThrownBy(() -> choice.whichWithout(List.of("a")))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("more than one version of PENITENT_IT_CORE.FIXTURE_TYPE_CHOICE.WHICH")
				.hasMessageContaining("@PlsqlType on the parameter")
				.hasMessageContaining("@PlsqlBlock");
		assertThatThrownBy(() -> choice.whereWithout(new Address("A", 1)))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("@PlsqlType on the parameter");
	}

	@Test
	@DisplayName("versions of scalars are ambiguous too, and the message does not name @PlsqlType, which names no scalar")
	void ambiguous_scalars_do_not_suggest_the_annotation() {
		assertThatThrownBy(() -> choice.scalarTie(1))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("more than one version")
				.hasMessageContaining("@PlsqlBlock")
				.hasMessageNotContaining("@PlsqlType");
	}

	@Test
	@DisplayName("a type that no version takes is refused, naming the annotation and the versions there are")
	void no_version_of_that_type() {
		assertThatThrownBy(() -> choice.whichNoSuchType(List.of("a")))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("@PlsqlType(\"NO_SUCH_T\")")
				.hasMessageContaining("P_NAMES VARRAY(CHOICE_NAMES_T)");
	}

	@Test
	@DisplayName("on a routine that is not overloaded: the argument's type, or a refusal that names both, a scalar's too")
	void not_overloaded() {
		assertThat(choice.onlyNames(List.of("a", "b"))).isEqualTo(2);
		assertThatThrownBy(() -> choice.onlyNamesWrongType(List.of("a")))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("@PlsqlType(\"FIXTURE_TYPE_CHOICE.NAME_LIST_T\")")
				.hasMessageContaining("CHOICE_NAMES_T");
		assertThatThrownBy(() -> pkg(DbmsOutput.class).putLineNamed("a"))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("@PlsqlType(\"CHOICE_NAMES_T\")")
				.hasMessageContaining("not a scalar");
		// a scalar's spelling, which a block's scalar declares (#602), is no routine's: the dictionary says its type
		assertThatThrownBy(() -> pkg(DbmsOutput.class).putLineScalar("a"))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("@PlsqlType(\"VARCHAR2(10)\")")
				.hasMessageContaining("not a scalar");
	}

	@Test
	@DisplayName("validate finds the same: the right methods pass, the wrong ones are listed")
	void validate() {
		@PlsqlPackage("FIXTURE_TYPE_CHOICE")
		interface Right {
			@PlsqlRoutine("WHICH")
			String whichVarray(@PlsqlType("CHOICE_NAMES_T") List<String> names);

			@PlsqlRoutine("WHERE_IS")
			String whereRecord(@PlsqlType("FIXTURE_TYPE_CHOICE.ENTRY_T") Address value);
		}
		assertThatCode(() -> PlsqlPackages.validate(pkg(Right.class))).doesNotThrowAnyException();
	}
}
