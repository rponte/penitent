package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlBoolean;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlSettings;
import io.github.rponte.penitent.PlsqlType;
import io.github.rponte.penitent.convert.PlsqlConvert;
import io.github.rponte.penitent.convert.PlsqlConverter;
import io.github.rponte.penitent.convert.PlsqlConverters;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.json.PlsqlJson;

/**
 * A block's scalar that declares its Oracle type (#602), with what else declares how its value crosses: an empty
 * {@code PlsqlOut}, read by the declared type; a {@code PlsqlJson} declared a {@code CLOB}, as its text;
 * {@code @PlsqlBoolean}'s literals; a converter,
 * on the parameter or in the settings, whose database side is what the type checks; and a record, whose class may name
 * a composite with {@code @PlsqlType}, or wrongly a scalar.
 */
class BlockScalarTypeCombinationsTest extends OracleIntegrationTest {

	/** An application's code, sent as its text. */
	record Sku(String code) {
	}

	public static final class SkuConverter implements PlsqlConverter<Sku, String> {

		@Override
		public String toDatabase(Sku value) {
			return value.code();
		}

		@Override
		public Sku fromDatabase(String value) {
			return new Sku(value);
		}
	}

	@PlsqlType("POSTAL_ADDRESS_T")
	record Address(String street, String city, String zipCode) {
	}

	/** A class that names a scalar's type, which a class cannot be. */
	@PlsqlType("VARCHAR2(10)")
	record Code(String value) {
	}

	interface Blocks {
		@PlsqlBlock("DECLARE c CLOB; BEGIN FOR i IN 1 .. 4 LOOP c := c || RPAD('a', 10000, 'a'); END LOOP; :t := c; END;")
		void clobOut(@PlsqlType("CLOB") PlsqlOut<String> t);

		@PlsqlBlock("DECLARE v VARCHAR2(1) := :b; BEGIN :result := v; END;")
		String literal(@PlsqlType("VARCHAR2(1)") @PlsqlBoolean(trueValue = "Y", falseValue = "N") Boolean b);

		@PlsqlBlock("BEGIN :result := LENGTH(:sku); END;")
		Long converted(@PlsqlType("VARCHAR2(5)") @PlsqlConvert(SkuConverter.class) Sku sku);

		@PlsqlBlock("DECLARE c CLOB := :doc; BEGIN :result := JSON_VALUE(c, '$.sku'); END;")
		String jsonAsClob(@PlsqlType("CLOB") PlsqlJson doc);
	}

	interface Registered {
		@PlsqlBlock("BEGIN :result := LENGTH(:sku); END;")
		Long converted(@PlsqlType("VARCHAR2(5)") Sku sku);
	}

	interface Wrong {
		@PlsqlBlock("BEGIN :result := LENGTH(:sku); END;")
		Long recordAsScalar(@PlsqlType("VARCHAR2(10)") Sku sku);

		@PlsqlBlock("BEGIN :result := LENGTH(:address); END;")
		Long compositeAsScalar(@PlsqlType("VARCHAR2(10)") Address address);
	}

	interface Collections {
		@PlsqlBlock("BEGIN :result := :names.COUNT; END;")
		Long listAsScalar(@PlsqlType("VARCHAR2(10)") java.util.List<String> names);

		@PlsqlBlock("BEGIN :result := :names.COUNT; END;")
		Long arrayAsScalar(@PlsqlType("VARCHAR2(10)") String[] names);

		@PlsqlBlock(value = "BEGIN :result := NAME_LIST_T('a'); END;", resultType = "VARCHAR2")
		java.util.List<String> listResultAsScalar();
	}

	interface ClassNamesScalar {
		@PlsqlBlock("BEGIN :result := LENGTH(:code); END;")
		Long take(Code code);

		@PlsqlBlock("BEGIN :result := NULL; END;")
		Code give();
	}

	private final Blocks blocks = PlsqlPackages.create(Blocks.class, DATA_SOURCE);

	@Test
	@DisplayName("an empty PlsqlOut is registered and read by the declared type: a CLOB of 40,000 characters, whole")
	void empty_out() {
		PlsqlOut<String> t = new PlsqlOut<>();
		blocks.clobOut(t);
		assertThat(t.get()).hasSize(40_000);
	}

	@Test
	@DisplayName("@PlsqlBoolean's literals go into the declared text, and its declared length holds them")
	void boolean_literals() {
		assertThat(blocks.literal(true)).isEqualTo("Y");
		assertThat(blocks.literal(false)).isEqualTo("N");
	}

	@Test
	@DisplayName("a PlsqlJson declared a CLOB goes as its text, as a routine's CLOB takes it")
	void json_as_clob() {
		assumeTrue(DATABASE_MAJOR_VERSION >= 12, "Oracle 11.2 has no JSON in SQL or PL/SQL, which came with 12c (#685)");
		assertThat(blocks.jsonAsClob(PlsqlJson.of("{\"sku\":\"MOUSE-81\"}"))).isEqualTo("MOUSE-81");
	}

	@Test
	@DisplayName("a converter on the parameter, or in the settings: its database side is checked by the declared type")
	void converters() {
		assertThat(blocks.converted(new Sku("ABC12"))).isEqualTo(5);
		assertThatThrownBy(() -> blocks.converted(new Sku("ABC123"))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining(":sku of the block of Blocks.converted is a VARCHAR2(5 BYTE)");

		Registered registered = PlsqlPackages.create(Registered.class, DATA_SOURCE,
				PlsqlSettings.defaults().withConverters(PlsqlConverters.of(new SkuConverter())));
		assertThat(registered.converted(new Sku("ABC12"))).isEqualTo(5);
		assertThatThrownBy(() -> registered.converted(new Sku("ABC123"))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining(":sku of the block of Registered.converted is a VARCHAR2(5 BYTE)");
	}

	@Test
	@DisplayName("a record and a composite declared as a scalar type, refused by validate, saying they are not scalars")
	void wrong_java_types() {
		Wrong wrong = PlsqlPackages.create(Wrong.class, DATA_SOURCE);
		assertThatThrownBy(() -> PlsqlPackages.validate(wrong)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining(":sku of the block of Wrong.recordAsScalar is declared as VARCHAR2(10), a scalar"
						+ " type, but is a Sku")
				.hasMessageContaining(":address of the block of Wrong.compositeAsScalar is declared as VARCHAR2(10)");
		assertThatThrownBy(() -> wrong.recordAsScalar(new Sku("A"))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining(":sku of the block of Wrong.recordAsScalar");
		assertThatThrownBy(() -> wrong.compositeAsScalar(new Address("a", "b", "c")))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining(":address of the block of Wrong.compositeAsScalar");
	}

	@Test
	@DisplayName("a List, an array and a List :result declared as a scalar type: the collection's type is what to name")
	void collection_as_scalar() {
		Collections collections = PlsqlPackages.create(Collections.class, DATA_SOURCE);
		assertThatThrownBy(() -> collections.listAsScalar(java.util.List.of("a")))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining(":names of the block of Collections.listAsScalar is declared as VARCHAR2(10), a"
						+ " scalar type, but is a List: name its composite or collection type in @PlsqlType");
		assertThatThrownBy(() -> collections.arrayAsScalar(new String[] { "a" }))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining(":names of the block of Collections.arrayAsScalar is declared as VARCHAR2(10), a"
						+ " scalar type, but is a String[]");
		assertThatThrownBy(collections::listResultAsScalar).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining(":result of the block of Collections.listResultAsScalar is declared as VARCHAR2, a"
						+ " scalar type, but is a List: name its composite or collection type in resultType");
		assertThatThrownBy(() -> PlsqlPackages.validate(collections)).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("3 methods");
	}

	@Test
	@DisplayName("a class whose @PlsqlType names a scalar's type is refused, saying a class names a composite")
	void class_names_a_scalar() {
		assertThatThrownBy(() -> PlsqlPackages.create(ClassNamesScalar.class, DATA_SOURCE).take(new Code("x")))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining(":code of the block of ClassNamesScalar.take is a Code, whose class declares"
						+ " @PlsqlType(\"VARCHAR2(10)\"), a scalar type: a class's @PlsqlType names the composite it is");
		assertThatThrownBy(() -> PlsqlPackages.create(ClassNamesScalar.class, DATA_SOURCE).give())
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining(":result of the block of ClassNamesScalar.give is a Code, whose class declares"
						+ " @PlsqlType(\"VARCHAR2(10)\"), a scalar type");
	}
}
