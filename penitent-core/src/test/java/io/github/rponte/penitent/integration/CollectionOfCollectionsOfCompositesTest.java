package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A collection of collections whose innermost elements are composites (#612): an OBJECT, a package RECORD and a
 * {@code %ROWTYPE}, as a parameter, a return value and a RECORD's field. A {@code null} element goes as a composite
 * does one level up: an OBJECT as {@code NULL}, a RECORD as one of {@code NULL} fields (#368), refused if a field is
 * {@code NOT NULL} (#436).
 */
class CollectionOfCollectionsOfCompositesTest extends OracleIntegrationTest {

	record Rec(BigDecimal id, String name) {
	}

	record Row(BigDecimal id, String name) {
	}

	record Address(String street, Integer num) {
	}

	record Holder(String title, List<List<Rec>> recs, List<List<Row>> gridRows, List<List<Address>> addresses) {
	}

	record Strict(BigDecimal id, String name) {
	}

	@PlsqlPackage("FIXTURE_NESTED_RECS")
	interface Recs {
		List<Rec> echoRecs(List<Rec> value);

		List<List<Rec>> echoRecGrid(List<List<Rec>> value);

		String recGridSeen(List<List<Rec>> value);

		List<List<Row>> echoRowGrid(List<List<Row>> value);

		List<List<Address>> echoAddressGrid(List<List<Address>> value);

		Holder echoHolder(Holder value);

		BigDecimal countStricts(List<List<Strict>> value);
	}

	private final Recs recs = pkg(Recs.class);

	private static final Rec A = new Rec(BigDecimal.ONE, "a");
	private static final Rec B = new Rec(BigDecimal.TEN, null);

	@Test
	@DisplayName("of a package RECORD, a NULL element as one of NULL fields, as a collection of them does")
	void of_records() {
		List<List<Rec>> grid = Arrays.asList(List.of(A), Arrays.asList(B, null), List.of(), null);
		List<Rec> echoedAlone = recs.echoRecs(Arrays.asList(B, null));

		assertThat(recs.echoRecGrid(grid)).isEqualTo(Arrays.asList(List.of(A), echoedAlone, List.of(), null));
		assertThat(recs.recGridSeen(grid)).isEqualTo("[1:a,][10:-,-:-,][][-]");
	}

	@Test
	@DisplayName("of a %ROWTYPE")
	void of_rows() {
		List<List<Row>> grid = Arrays.asList(List.of(new Row(BigDecimal.ONE, "a")),
				List.of(new Row(BigDecimal.TEN, null), new Row(null, "c")), List.of());

		assertThat(recs.echoRowGrid(grid)).isEqualTo(grid);
	}

	@Test
	@DisplayName("of an OBJECT, a NULL element as NULL")
	void of_objects() {
		List<List<Address>> grid = Arrays.asList(List.of(new Address("a", 1)), Arrays.asList(new Address("b", 2), null),
				List.of());

		assertThat(recs.echoAddressGrid(grid)).isEqualTo(grid);
	}

	@Test
	@DisplayName("as fields of a package RECORD: of RECORDs, of %ROWTYPEs and of OBJECTs")
	void as_fields() {
		Holder holder = new Holder("h", List.of(List.of(A, B)), List.of(List.of(new Row(BigDecimal.ONE, "r"))),
				List.of(List.of(new Address("s", 3)), List.of()));

		assertThat(recs.echoHolder(holder)).isEqualTo(holder);
	}

	@Test
	@DisplayName("of a RECORD with a NOT NULL field: a null in it, and a null element, refused before the call")
	void not_null_field() {
		assertThat(recs.countStricts(List.of(List.of(new Strict(BigDecimal.ONE, "a"))))).isEqualByComparingTo("1");
		assertThatThrownBy(() -> recs.countStricts(List.of(List.of(new Strict(BigDecimal.ONE, null)))))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("NAME of ")
				.hasMessageContaining("is NOT NULL");
		assertThatThrownBy(() -> recs.countStricts(List.of(Arrays.asList(new Strict(BigDecimal.ONE, "a"), null))))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("element 2 of ")
				.hasMessageContaining("NAME is NOT NULL");
	}
}
