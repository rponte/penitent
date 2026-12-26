package io.github.rponte.penitent.internal.binding;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.internal.convert.CollectionType;
import io.github.rponte.penitent.internal.convert.OracleScalar;
import io.github.rponte.penitent.internal.convert.OracleType;
import io.github.rponte.penitent.internal.convert.ScalarCodec;
import io.github.rponte.penitent.internal.convert.Where;

/**
 * The one walk that writes a collection's elements (#614), what it does before it reaches the driver: the elements of
 * an array or a {@code Collection}, the refusal of anything else, and each element's writer as it is picked.
 */
class ArrayBinderTest {

	private static final CollectionType NUMBERS = new CollectionType("APP.NUMBERS_T", OracleScalar.of("NUMBER"));

	private static final Where.Elements WHERE = new Where.Elements(new Where.Named("APP.NUMBERS_T"));

	@Test
	@DisplayName("the elements of an array of objects, of a Collection and of an array of primitives; none of another"
			+ " value")
	void elements() {
		Object[] array = { 1, 2 };
		assertThat(ArrayBinder.elementsOf(array)).isSameAs(array);
		assertThat(ArrayBinder.elementsOf(List.of(1, 2))).containsExactly(1, 2);
		assertThat(ArrayBinder.elementsOf(new int[] { 1, 2 })).containsExactly(1, 2);
		assertThat(ArrayBinder.elementsOf("12")).isNull();
	}

	@Test
	@DisplayName("a value that is neither an array nor a Collection is refused as the path refuses it")
	void not_a_collection() {
		ArrayBinder binder = new ArrayBinder(NUMBERS, WHERE, ArrayBinder.scalar(OracleType.of(NUMBERS.scalar()),
				(e, index) -> e), false, literals -> sent -> sent,
				value -> new PlsqlMappingException("not a collection: " + value));

		assertThatThrownBy(() -> binder.write("12", null, null, null, false)).isInstanceOf(PlsqlMappingException.class)
				.hasMessage("not a collection: 12");
	}

	@Test
	@DisplayName("written as a routine's output, as a stub's value, a collection of BOOLEAN is not checked against the"
			+ " driver, which does not send it (#558)")
	void booleans_as_output() {
		CollectionType flags = new CollectionType("APP.FLAGS_T", OracleScalar.of("BOOLEAN"));
		ArrayBinder binder = new ArrayBinder(flags, WHERE, ArrayBinder.scalar(OracleType.of(flags.scalar()),
				(e, index) -> e), true, literals -> sent -> sent,
				value -> new PlsqlMappingException("not a collection"));

		assertThat(binder.booleans()).isTrue();
		// no session: had it checked the driver, it would have failed on it, before the value
		assertThatThrownBy(() -> binder.write("12", null, null, null, true)).hasMessage("not a collection");
	}

	@Test
	@DisplayName("a scalar element: null as it is, without its type; a refusal of its value framed by the path")
	void scalar() throws Exception {
		assertThat(ArrayBinder.scalar(null, (e, index) -> e).write(null, 0, WHERE, null, null, null, null, false))
				.isNull();

		ArrayBinder.Element numbers = ArrayBinder.scalar(OracleType.of(NUMBERS.scalar()),
				(e, index) -> new PlsqlMappingException("element " + (index + 1) + ": " + e.getMessage(), e));
		assertThatThrownBy(() -> numbers.write(new java.math.BigDecimal("1E+200"), 2, WHERE, null, sent -> ScalarCodec.encode(sent, null),
				null, null, false)).isInstanceOf(PlsqlMappingException.class).hasMessageStartingWith("element 3: ")
				.hasCauseInstanceOf(ScalarCodec.ConversionException.class);
	}

	@Test
	@DisplayName("an element that is itself a collection: null as it is; a Java element that is neither a List nor an"
			+ " array refused")
	void collection() throws Exception {
		CollectionType matrix = new CollectionType("APP.MATRIX_T", NUMBERS, "NUMBERS_T", null);
		ArrayBinder inner = new ArrayBinder(NUMBERS, WHERE, ArrayBinder.scalar(OracleType.of(NUMBERS.scalar()),
				(e, index) -> e), false, literals -> sent -> sent, value -> new PlsqlMappingException("inner"));
		ArrayBinder.Element rows = ArrayBinder.collection(inner, matrix.bindName());

		assertThat(rows.write(null, 0, WHERE, null, null, null, null, false)).isNull();
		assertThatThrownBy(() -> rows.write("12", 0, WHERE, null, null, null, null, false))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessage("an element of APP.MATRIX_T is a collection (APP.NUMBERS_T), but the Java element is"
						+ " java.lang.String; send a List or an array");
	}

	@Test
	@DisplayName("read: each element by its reader, into a List, or into the array Java declares")
	void read() throws Exception {
		ArrayBinder.ElementReader twice = (element, connection) -> element == null ? null : (Integer) element * 2;

		assertThat(ArrayBinder.forReading(NUMBERS, twice, null).read(new Object[] { 1, null, 3 }, null))
				.isEqualTo(java.util.Arrays.asList(2, null, 6));
		assertThat(ArrayBinder.forReading(NUMBERS, twice, Integer.class).read(new Object[] { 1, null, 3 }, null))
				.isEqualTo(new Integer[] { 2, null, 6 });
	}

	@Test
	@DisplayName("a binder made to read does not write, and one made to write does not read")
	void one_side() {
		ArrayBinder reads = ArrayBinder.forReading(NUMBERS, (element, connection) -> element, null);
		ArrayBinder writes = new ArrayBinder(NUMBERS, WHERE, ArrayBinder.scalar(OracleType.of(NUMBERS.scalar()),
				(e, index) -> e), false, literals -> sent -> sent, value -> new PlsqlMappingException("no"));

		assertThatThrownBy(() -> reads.write(List.of(1), null, null, null, false))
				.isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> writes.read(new Object[0], null)).isInstanceOf(IllegalStateException.class);
	}

	@Test
	@DisplayName("a slot's binder: none until one is kept; the one kept for its collection; none for another one, as"
			+ " one described again")
	void held() {
		ArrayBinder.Held held = new ArrayBinder.Held();
		CollectionType again = new CollectionType("APP.NUMBERS_T", OracleScalar.of("NUMBER"));
		ArrayBinder made = ArrayBinder.forReading(NUMBERS, (element, connection) -> element, null);

		assertThat(held.of(NUMBERS)).isNull();
		assertThat(held.keep(made)).isSameAs(made);
		assertThat(held.of(NUMBERS)).isSameAs(made);
		assertThat(again).isEqualTo(NUMBERS);
		assertThat(held.of(again)).isNull();
	}
}
