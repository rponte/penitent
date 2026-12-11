package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.math.BigDecimal;
import java.sql.Array;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.ThrowingSupplier;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A cursor's column that is a collection, a nested table or a {@code VARRAY}, which Penitent does not read yet (#408),
 * refused before any row, whatever the property's type, in every place a cursor is read (#409). Before, an
 * {@code Object} got the driver's {@code oracle.sql.ARRAY}, a String was refused naming a JDK proxy, and a
 * {@code List} was refused only at the first row, so an empty cursor passed. A column no property claims is left alone.
 */
class CollectionColumnRefusalTest extends OracleIntegrationTest {

	public record PersonAsObject(BigDecimal id, Object names) {
	}

	public record PersonAsText(BigDecimal id, String names) {
	}

	public record PersonAsList(BigDecimal id, List<String> names) {
	}

	public record PersonAsArray(BigDecimal id, Array names) {
	}

	public static class PersonBean {
		private BigDecimal id;
		private Object names;

		public BigDecimal getId() {
			return id;
		}

		public void setId(BigDecimal id) {
			this.id = id;
		}

		public Object getNames() {
			return names;
		}

		public void setNames(Object names) {
			this.names = names;
		}
	}

	public record PersonId(BigDecimal id) {
	}

	public record PersonName(BigDecimal id, String name) {
	}

	/** PERSON_NAMES_T, an OBJECT with a collection attribute. */
	public record PersonNames(BigDecimal id, List<String> names) {
	}

	public record PersonHolder(BigDecimal id, PersonNames person) {
	}

	@PlsqlPackage("FIXTURE_COLLECTION_COLUMNS")
	interface People {
		@PlsqlRoutine("NAMES")
		List<PersonAsObject> asObjects();

		@PlsqlRoutine("NAMES")
		List<PersonAsText> asTexts();

		@PlsqlRoutine("NAMES")
		List<PersonAsList> asLists();

		@PlsqlRoutine("NAMES")
		List<PersonAsArray> asArrays();

		@PlsqlRoutine("NAMES")
		List<PersonBean> asBeans();

		@PlsqlRoutine("NAMES")
		List<PersonId> ids();

		@PlsqlRoutine("CODES")
		List<PersonAsObject> codes();

		void outNames(PlsqlOut<List<PersonAsObject>> pNames);

		@PlsqlRoutine("NO_NAMES")
		List<PersonAsObject> noNames();

		@PlsqlRoutine("NO_NAMES")
		List<PersonAsList> noNamesAsLists();

		@PlsqlRoutine("NAMES_ONLY")
		List<Object> namesOnly();

		@PlsqlRoutine("NAMES_ONLY")
		List<String> namesOnlyAsTexts();

		List<PersonName> namesAsRows();

		List<PersonHolder> namesInObjects();
	}

	interface Blocks {
		@PlsqlBlock("begin open :result for select 1 as id, cast(multiset(select 'a' from dual) as name_list_t)"
				+ " as names from dual; end;")
		List<PersonAsObject> names();
	}

	private static People people() {
		return PlsqlPackages.create(People.class, DATA_SOURCE);
	}

	private static String refusal(ThrowingSupplier<?> call) {
		Throwable thrown = catchThrowable(() -> call.get());
		assertThat(thrown).isInstanceOf(PlsqlMappingException.class);
		return thrown.getMessage();
	}

	private static final String COLLECTION = " is a collection, PENITENT_IT_CORE.NAME_LIST_T, which Penitent does not"
			+ " read from a cursor yet: select its elements as rows of their own, with TABLE() and their parent's key,"
			+ " or return it as an attribute of an OBJECT column";

	@Test
	@DisplayName("a record's property of any type, Object, String, List or java.sql.Array, and a JavaBean's: refused"
			+ " naming the property, the column and the collection's type")
	void property() {
		assertThat(refusal(people()::asObjects)).endsWith("PersonAsObject.names: cursor column NAMES" + COLLECTION);
		assertThat(refusal(people()::asTexts)).endsWith("PersonAsText.names: cursor column NAMES" + COLLECTION);
		assertThat(refusal(people()::asLists)).endsWith("PersonAsList.names: cursor column NAMES" + COLLECTION);
		assertThat(refusal(people()::asArrays)).endsWith("PersonAsArray.names: cursor column NAMES" + COLLECTION);
		assertThat(refusal(people()::asBeans)).endsWith("PersonBean.names: cursor column NAMES" + COLLECTION);
	}

	@Test
	@DisplayName("a VARRAY")
	void varray() {
		assertThat(refusal(people()::codes)).endsWith("PersonAsObject.names: cursor column NAMES is a collection,"
				+ " PENITENT_IT_CORE.NUMBER_VARRAY_T, which Penitent does not read from a cursor yet: select its"
				+ " elements as rows of their own, with TABLE() and their parent's key, or return it as an attribute of"
				+ " an OBJECT column");
	}

	@Test
	@DisplayName("every place a cursor is read: an OUT, whose PlsqlOut keeps its value, a block's, a cursor of no rows,"
			+ " and a one-column cursor")
	void places() {
		PlsqlOut<List<PersonAsObject>> out = PlsqlOut.of(List.of());
		assertThat(refusal(() -> {
			people().outNames(out);
			return null;
		})).endsWith("PersonAsObject.names: cursor column NAMES" + COLLECTION);
		assertThat(out.get()).isEmpty();
		assertThat(refusal(PlsqlPackages.create(Blocks.class, DATA_SOURCE)::names))
				.endsWith("PersonAsObject.names: cursor column NAMES" + COLLECTION);
		assertThat(refusal(people()::noNames)).endsWith("PersonAsObject.names: cursor column NAMES" + COLLECTION);
		assertThat(refusal(people()::noNamesAsLists)).endsWith("PersonAsList.names: cursor column NAMES"
				+ COLLECTION);
		assertThat(refusal(people()::namesOnly)).endsWith("cursor column NAMES" + COLLECTION);
		assertThat(refusal(people()::namesOnlyAsTexts)).endsWith("cursor column NAMES" + COLLECTION);
	}

	@Test
	@DisplayName("a column no property claims is left alone, and the ways out are read: the elements as rows, and the"
			+ " collection inside an OBJECT column")
	void left_alone_and_ways_out() {
		assertThat(people().ids()).containsExactly(new PersonId(BigDecimal.ONE), new PersonId(BigDecimal.valueOf(2)));
		assertThat(people().namesAsRows()).containsExactly(new PersonName(BigDecimal.ONE, "a"),
				new PersonName(BigDecimal.ONE, "b"));
		assertThat(people().namesInObjects()).containsExactly(new PersonHolder(BigDecimal.ONE,
				new PersonNames(BigDecimal.ONE, List.of("a", "b"))));
	}
}
