package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.PlsqlType;
import io.github.rponte.penitent.convert.PlsqlConvert;
import io.github.rponte.penitent.convert.PlsqlConverter;
import io.github.rponte.penitent.convert.PlsqlConverters;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.integration.ConvertersTest.TaxId;
import io.github.rponte.penitent.integration.ConvertersTest.TaxIdConverter;

/**
 * A converter of the innermost elements of a collection of collections is refused, on every path, naming the way out
 * (#612): the converter's database type in its place, which Java then converts.
 */
class ConverterOfNestedCollectionsTest extends OracleIntegrationTest {

	private static final String WAY_OUT = "a converter of TaxId applies to a scalar value, or to the elements of a"
			+ " collection of scalars, not to the innermost elements of a collection of collections; declare ";

	record Grid(@PlsqlConvert(TaxIdConverter.class) List<List<TaxId>> cells) {
	}

	record GlobalGrid(List<List<TaxId>> cells) {
	}

	@PlsqlPackage("FIXTURE_SHAPES")
	interface Shapes {
		@PlsqlRoutine("ECHO_MATRIX")
		List<List<String>> send(@PlsqlConvert(TaxIdConverter.class) List<List<TaxId>> value);

		@PlsqlRoutine("ECHO_MATRIX")
		@PlsqlConvert(TaxIdConverter.class)
		List<List<TaxId>> read(List<List<String>> value);

		@PlsqlRoutine("ECHO_MATRIX")
		List<List<String>> sendArrays(@PlsqlConvert(TaxIdConverter.class) TaxId[][] value);
	}

	@PlsqlPackage("FIXTURE_SHAPES")
	interface GlobalShapes {
		@PlsqlRoutine("ECHO_MATRIX")
		List<List<String>> send(List<List<TaxId>> value);
	}

	@PlsqlPackage("FIXTURE_NESTED_ATTRS")
	interface Grids {
		@PlsqlRoutine("ECHO_GRID")
		Grid echo(Grid value);
	}

	@PlsqlPackage("FIXTURE_NESTED_ATTRS")
	interface GlobalGrids {
		@PlsqlRoutine("ECHO_GRID")
		GlobalGrid echo(GlobalGrid value);
	}

	interface Blocks {
		@PlsqlBlock("declare m MATRIX_T := :value; begin :result := m.count; end;")
		Integer count(@PlsqlType("MATRIX_T") @PlsqlConvert(TaxIdConverter.class) List<List<TaxId>> value);

		@PlsqlBlock("begin :value := MATRIX_T(NAME_LIST_T('a')); end;")
		void out(@PlsqlType("MATRIX_T") @PlsqlConvert(TaxIdConverter.class) PlsqlOut<List<List<TaxId>>> value);
	}

	private static final PlsqlConverters GLOBAL = PlsqlConverters.of(
			PlsqlConverter.ofNullable(TaxId.class, String.class, TaxId::value, TaxId::new));

	private static final List<List<TaxId>> CELLS = List.of(List.of(new TaxId("a")));

	@Test
	@DisplayName("on a parameter and a return value, a List of Lists and an array of arrays")
	void parameter_and_return() {
		Shapes shapes = pkg(Shapes.class);

		assertThatThrownBy(() -> shapes.send(CELLS)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("parameter value: " + WAY_OUT + "List<List<String>>, the converter's database"
						+ " type, and convert in Java");
		assertThatThrownBy(() -> shapes.read(List.of(List.of("a")))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("the return value: " + WAY_OUT + "List<List<String>>");
		assertThatThrownBy(() -> shapes.sendArrays(new TaxId[][] { { new TaxId("a") } }))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining(WAY_OUT + "String[][]");
	}

	@Test
	@DisplayName("registered for the proxy, not declared on the parameter")
	void registered() {
		GlobalShapes shapes = PlsqlPackages.create(GlobalShapes.class, DATA_SOURCE, GLOBAL);

		assertThatThrownBy(() -> shapes.send(CELLS)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("parameter value: " + WAY_OUT + "List<List<String>>");
	}

	@Test
	@DisplayName("on an attribute, declared and registered")
	void attribute() {
		assertThatThrownBy(() -> pkg(Grids.class).echo(new Grid(CELLS))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("is PENITENT_IT_CORE.MATRIX_T, a collection of collections, and Grid.cells has a"
						+ " converter: " + WAY_OUT + "List<List<String>>, the converter's database type, and convert in"
						+ " Java");
		GlobalGrids grids = PlsqlPackages.create(GlobalGrids.class, DATA_SOURCE, GLOBAL);
		assertThatThrownBy(() -> grids.echo(new GlobalGrid(CELLS))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("GlobalGrid.cells has a converter: " + WAY_OUT + "List<List<String>>");
	}

	@Test
	@DisplayName("on a block's parameter, sent and received")
	void block() {
		Blocks blocks = PlsqlPackages.create(Blocks.class, DATA_SOURCE);

		assertThatThrownBy(() -> blocks.count(CELLS)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("parameter value: " + WAY_OUT + "List<List<String>>");
		assertThatThrownBy(() -> blocks.out(new PlsqlOut<>())).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("parameter value: " + WAY_OUT + "List<List<String>>");
	}
}
