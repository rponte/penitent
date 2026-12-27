package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.convert.PlsqlConvert;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A collection of collections as an attribute (#612), written and read as it is as a parameter: of an OBJECT, of a
 * package RECORD, of a {@code %ROWTYPE}, and one whose innermost elements are OBJECTs.
 */
class CollectionOfCollectionsAttributeTest extends OracleIntegrationTest {

	record Grid(List<List<String>> cells) {
	}

	record GridOfArrays(String[][] cells) {
	}

	record Report(String title, List<List<String>> cells, List<List<String>> local) {
	}

	record Address(String street, Integer num) {
	}

	record SiteMap(String name, List<List<Address>> blocks) {
	}

	record WordGrid(BigDecimal id, List<List<String>> cells) {
	}

	record FlatGrid(List<String> cells) {
	}

	record StampSheet(List<List<OffsetDateTime>> stamps) {
	}

	record LocalStampSheet(List<List<LocalDateTime>> stamps) {
	}

	record FlagSheet(List<List<Boolean>> flags) {
	}

	record TaxIdGrid(@PlsqlConvert(ConvertersTest.TaxIdConverter.class) List<List<ConvertersTest.TaxId>> cells) {
	}

	@PlsqlPackage("FIXTURE_NESTED_ATTRS")
	interface Nested {
		Grid echoGrid(Grid value);

		@PlsqlRoutine("ECHO_GRID")
		GridOfArrays echoGridOfArrays(GridOfArrays value);

		String gridSeen(Grid value);

		Report echoReport(Report value);

		String reportSeen(Report value);

		SiteMap echoSiteMap(SiteMap value);

		WordGrid echoWordGrid(WordGrid value);

		Grid newGrid();

		@PlsqlRoutine("ECHO_GRID")
		FlatGrid echoFlatGrid(FlatGrid value);

		StampSheet echoStampSheet(StampSheet value);

		@PlsqlRoutine("ECHO_STAMP_SHEET")
		LocalStampSheet echoLocalStampSheet(LocalStampSheet value);

		FlagSheet echoFlagSheet(FlagSheet value);

		String flagSheetSeen(FlagSheet value);

		@PlsqlRoutine("ECHO_GRID")
		TaxIdGrid echoTaxIdGrid(TaxIdGrid value);
	}

	private final Nested nested = pkg(Nested.class);

	@Test
	@DisplayName("of an OBJECT, written and read, an inner one empty and one NULL")
	void of_an_object() {
		Grid grid = new Grid(Arrays.asList(List.of("a", "b"), List.of(), null, Arrays.asList("c", null)));

		assertThat(nested.echoGrid(grid)).isEqualTo(grid);
		assertThat(nested.gridSeen(grid)).isEqualTo("[2:a,b,][0:][-][2:c,-,]");
	}

	@Test
	@DisplayName("of an OBJECT, the attribute NULL and empty")
	void null_and_empty() {
		assertThat(nested.echoGrid(new Grid(null))).isEqualTo(new Grid(null));
		assertThat(nested.gridSeen(new Grid(null))).isEqualTo("null");
		assertThat(nested.echoGrid(new Grid(List.of()))).isEqualTo(new Grid(List.of()));
	}

	@Test
	@DisplayName("of an OBJECT, built by the routine")
	void built_by_the_routine() {
		assertThat(nested.newGrid()).isEqualTo(new Grid(Arrays.asList(List.of("a", "b"), List.of(), null)));
	}

	@Test
	@DisplayName("of an OBJECT, declared T[][] in Java")
	void as_arrays() {
		GridOfArrays echoed = nested.echoGridOfArrays(new GridOfArrays(new String[][] { { "a" }, { "b", "c" } }));

		assertThat(echoed.cells()).isDeepEqualTo(new String[][] { { "a" }, { "b", "c" } });
	}

	@Test
	@DisplayName("of a package RECORD, of a schema type and of one of the package")
	void of_a_record() {
		Report report = new Report("t", List.of(List.of("a"), List.of("b")), List.of(List.of("x", "y")));

		assertThat(nested.echoReport(report)).isEqualTo(report);
		assertThat(nested.reportSeen(report)).isEqualTo("t/2/a/1/y");
	}

	@Test
	@DisplayName("whose innermost elements are OBJECTs, a NULL one among them")
	void of_objects() {
		SiteMap map = new SiteMap("m", Arrays.asList(List.of(new Address("a", 1)),
				Arrays.asList(new Address("b", 2), null), List.of()));

		assertThat(nested.echoSiteMap(map)).isEqualTo(map);
	}

	@Test
	@DisplayName("of a %ROWTYPE, a VARRAY of VARRAYs")
	void of_a_rowtype() {
		WordGrid grid = new WordGrid(BigDecimal.ONE, List.of(List.of("a", "b"), List.of("c")));

		assertThat(nested.echoWordGrid(grid)).isEqualTo(grid);
	}

	@Test
	@DisplayName("a Java property that does not match the levels is refused, before the call")
	void levels_that_do_not_match() {
		assertThatThrownBy(() -> nested.echoFlatGrid(new FlatGrid(List.of("a"))))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("CELLS of")
				.hasMessageContaining("MATRIX_T holds collections")
				.hasMessageContaining("not java.lang.String");
	}

	@Test
	@DisplayName("a converter is refused, as on a parameter")
	void a_converter() {
		assertThatThrownBy(() -> nested.echoTaxIdGrid(new TaxIdGrid(List.of(List.of(new ConvertersTest.TaxId("a"))))))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("CELLS of")
				.hasMessageContaining("a collection of collections")
				.hasMessageContaining("has a converter")
				.hasMessageContaining("declare List<List<String>>, the converter's database type, and convert in Java");
	}

	@Test
	@DisplayName("an inner element beyond its declared length is refused, named with its collection and the attribute")
	void an_inner_element_too_long() {
		assertThatThrownBy(() -> nested.echoGrid(new Grid(List.of(List.of("a", "a".repeat(61))))))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("element 2 of PENITENT_IT_CORE.NAME_LIST_T in CELLS of PENITENT_IT_CORE.GRID_T is a"
						+ " VARCHAR2(60 BYTE)");
	}

	@Test
	@DisplayName("of TIMESTAMP WITH TIME ZONE, the offset kept; a LocalDateTime refused as the binding is made")
	void of_time_zones() {
		OffsetDateTime at = OffsetDateTime.of(2026, 12, 27, 10, 30, 0, 0, ZoneOffset.ofHours(-3));
		StampSheet sheet = new StampSheet(List.of(List.of(at), List.of(at.plusDays(1), at.plusDays(2))));

		assertThat(nested.echoStampSheet(sheet)).isEqualTo(sheet);
		assertThatThrownBy(() -> nested.echoLocalStampSheet(new LocalStampSheet(List.of(List.of(at.toLocalDateTime())))))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("STAMPS of")
				// refused as the binding is made, naming the property, not as the value is written
				.hasMessageContaining("and LocalStampSheet.stamps: LocalDateTime");
	}

	@Test
	@DisplayName("of NUMBER read and written as Boolean, by the innermost element's flag, NULL included")
	void of_flags() {
		FlagSheet sheet = new FlagSheet(List.of(List.of(true, false), Arrays.asList((Boolean) null)));

		assertThat(nested.echoFlagSheet(sheet)).isEqualTo(sheet);
		assertThat(nested.flagSheetSeen(sheet)).isEqualTo("1,0,;-,;");
	}
}
