package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.convert.PlsqlConvert;
import io.github.rponte.penitent.convert.PlsqlConverter;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.json.PlsqlJson;

/**
 * {@link PlsqlJson} where it binds (#136). In a routine, the dictionary says the Oracle type: Oracle's {@code JSON},
 * natively or through the carriers of driver 19, or a {@code VARCHAR2} or a {@code CLOB}, as JSON lives on 19c, whose
 * text the Java type declares to be JSON. In a block, which has no dictionary, it is always Oracle's {@code JSON}, and
 * refused before the call where that type does not cross: a 19c database, or driver 19.
 */
class PlsqlJsonIntegrationTest extends OracleIntegrationTest {

	private static final int DRIVER_MAJOR_VERSION = new oracle.jdbc.OracleDriver().getMajorVersion();

	private static void assumeJsonType() {
		assumeTrue(DATABASE_MAJOR_VERSION >= 21, "Oracle's JSON type exists only from 21c on");
	}

	private static boolean blockCarriesJson() {
		return DATABASE_MAJOR_VERSION >= 21 && DRIVER_MAJOR_VERSION >= 21;
	}

	// ---- a routine's JSON argument

	@PlsqlPackage("FIXTURE_JSON")
	interface Documents {
		PlsqlJson echo(PlsqlJson pDoc);

		@PlsqlRoutine("NULL_DOC")
		PlsqlJson nullDoc();

		@PlsqlRoutine("NULL_DOC")
		Optional<PlsqlJson> maybe();

		PlsqlJson scalar();

		BigDecimal lengthOf(PlsqlJson pDoc);

		void outDoc(PlsqlOut<PlsqlJson> pDoc);

		void wrap(PlsqlOut<PlsqlJson> pDoc);

		String kind(PlsqlJson pValue);

		List<JsonRow> rows();
	}

	record JsonRow(BigDecimal id, PlsqlJson doc) {
	}

	@Test
	@DisplayName("a JSON argument and return value, equal to what was sent though the database rewrites it")
	void json_argument() {
		assumeJsonType();
		Documents documents = pkg(Documents.class);
		PlsqlJson sent = PlsqlJson.of("{\"sku\": \"MOUSE-81\", \"price\": 24.90}");

		PlsqlJson back = documents.echo(sent);

		assertThat(back).isEqualTo(sent);
		assertThat(back.map()).containsEntry("price", new BigDecimal("24.9"));
		assertThat(documents.echo(null)).isNull();
		assertThat(documents.nullDoc()).isNull();
		assertThat(documents.maybe()).isEmpty();
		assertThat(documents.scalar().value()).isEqualTo(new BigDecimal("42"));
		assertThat(documents.echo(PlsqlJson.of("null")).value()).isNull();
	}

	@Test
	@DisplayName("a large document, above 32 KB")
	void large_document() {
		assumeJsonType();
		String text = "{\"text\":\"" + "x".repeat(100_000) + "\"}";

		assertThat(pkg(Documents.class).lengthOf(PlsqlJson.of(text))).isEqualByComparingTo("100011");
		assertThat(pkg(Documents.class).echo(PlsqlJson.of(text)).map().get("text")).asString().hasSize(100_000);
	}

	@Test
	@DisplayName("OUT and IN OUT")
	void json_outputs() {
		assumeJsonType();
		PlsqlOut<PlsqlJson> out = new PlsqlOut<>();
		pkg(Documents.class).outDoc(out);
		assertThat(out.get()).isEqualTo(PlsqlJson.of("{\"out\":true}"));

		PlsqlOut<PlsqlJson> inOut = PlsqlOut.of(PlsqlJson.of("{\"a\":1}"));
		pkg(Documents.class).wrap(inOut);
		assertThat(inOut.get()).isEqualTo(PlsqlJson.of("{\"wrapped\":{\"a\":1}}"));
	}

	@Test
	@DisplayName("given overloads f(JSON) and f(VARCHAR2), a PlsqlJson picks JSON")
	void picks_the_json_overload() {
		assumeJsonType();

		assertThat(pkg(Documents.class).kind(PlsqlJson.of("{}"))).isEqualTo("JSON");
	}

	@Test
	@DisplayName("a cursor's JSON column, with driver 21 or later: driver 19 fails on the column itself")
	void json_column() {
		assumeJsonType();
		assumeTrue(DRIVER_MAJOR_VERSION >= 21, "driver 19 fails on a JSON column before the library sees it");

		assertThat(pkg(Documents.class).rows()).containsExactly(
				new JsonRow(new BigDecimal("1"), PlsqlJson.of("{\"name\":\"one\"}")), new JsonRow(new BigDecimal("2"), null));
	}

	// ---- JSON as text, as on 19c: on every version

	@PlsqlPackage("FIXTURE_JSON_TEXT")
	interface AsText {
		PlsqlJson echoVarchar(PlsqlJson pDoc);

		PlsqlJson echoClob(PlsqlJson pDoc);

		BigDecimal lengthOf(PlsqlJson pDoc);

		void outClob(PlsqlOut<PlsqlJson> pDoc);

		void wrapClob(PlsqlOut<PlsqlJson> pDoc);

		PlsqlJson notJson();

		List<TextRow> rows();
	}

	record TextRow(BigDecimal id, PlsqlJson doc, PlsqlJson big) {
	}

	@Test
	@DisplayName("a VARCHAR2 and a CLOB take the document as its text, and give it back as a PlsqlJson")
	void text_arguments() {
		AsText text = pkg(AsText.class);
		PlsqlJson sent = PlsqlJson.of("{\"sku\":\"MOUSE-81\"}");

		assertThat(text.echoVarchar(sent)).isEqualTo(sent);
		assertThat(text.echoVarchar(sent).text()).isEqualTo("{\"sku\":\"MOUSE-81\"}");
		assertThat(text.echoClob(sent)).isEqualTo(sent);
		assertThat(text.echoVarchar(null)).isNull();
		assertThat(text.echoClob(null)).isNull();
	}

	@Test
	@DisplayName("a CLOB above 32 KB")
	void large_clob() {
		String text = "{\"text\":\"" + "x".repeat(100_000) + "\"}";

		assertThat(pkg(AsText.class).lengthOf(PlsqlJson.of(text))).isEqualByComparingTo("100011");
		assertThat(pkg(AsText.class).echoClob(PlsqlJson.of(text)).text()).isEqualTo(text);
	}

	@Test
	@DisplayName("a CLOB's OUT and IN OUT")
	void text_outputs() {
		PlsqlOut<PlsqlJson> out = new PlsqlOut<>();
		pkg(AsText.class).outClob(out);
		assertThat(out.get()).isEqualTo(PlsqlJson.of("{\"out\":true}"));

		PlsqlOut<PlsqlJson> inOut = PlsqlOut.of(PlsqlJson.of("[1]"));
		pkg(AsText.class).wrapClob(inOut);
		assertThat(inOut.get()).isEqualTo(PlsqlJson.of("{\"wrapped\":[1]}"));
	}

	@Test
	@DisplayName("a text that is not JSON is refused when read, naming where it came from")
	void text_that_is_not_json() {
		assertThatThrownBy(() -> pkg(AsText.class).notJson())
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("FIXTURE_JSON_TEXT.NOT_JSON")
				.hasMessageContaining("not JSON")
				.hasMessageContaining("String");
	}

	@Test
	@DisplayName("a cursor's VARCHAR2 and CLOB columns")
	void text_columns() {
		assertThat(pkg(AsText.class).rows()).containsExactly(
				new TextRow(new BigDecimal("1"), PlsqlJson.of("{\"name\":\"one\"}"), PlsqlJson.of("[1,2]")),
				new TextRow(new BigDecimal("2"), null, null));
	}

	@PlsqlPackage("FIXTURE_JSON_TEXT")
	interface Composites {
		TextDoc echoDoc(TextDoc pDoc);

		List<PlsqlJson> echoList(List<PlsqlJson> pDocs);
	}

	@io.github.rponte.penitent.PlsqlType("JSON_TEXT_DOC_T")
	record TextDoc(BigDecimal id, PlsqlJson doc, PlsqlJson big) {
	}

	@Test
	@DisplayName("an object's VARCHAR2 and CLOB attributes, and a collection's VARCHAR2 elements")
	void attributes_and_elements() {
		TextDoc doc = new TextDoc(new BigDecimal("1"), PlsqlJson.of("{\"a\":1}"), PlsqlJson.of("[true]"));
		List<PlsqlJson> docs = java.util.Arrays.asList(PlsqlJson.of("{\"a\":1}"), null, PlsqlJson.of("\"s\""));

		assertThat(pkg(Composites.class).echoDoc(doc)).isEqualTo(doc);
		assertThat(pkg(Composites.class).echoDoc(new TextDoc(BigDecimal.ONE, null, null)))
				.isEqualTo(new TextDoc(BigDecimal.ONE, null, null));
		assertThat(pkg(Composites.class).echoList(docs)).isEqualTo(docs);
	}

	// ---- a block: always Oracle's JSON type

	interface Blocks {
		@PlsqlBlock("begin :result := :doc; end;")
		PlsqlJson echo(PlsqlJson doc);

		@PlsqlBlock("begin :result := json_value(:doc, '$.sku'); end;")
		String skuOf(PlsqlJson doc);

		@PlsqlBlock("begin :result := json_object('sku' value :sku returning json); end;")
		PlsqlJson made(String sku);

		@PlsqlBlock("begin :result := case when :doc is null then 'null' else 'not null' end; end;")
		String nullness(PlsqlJson doc);

		@PlsqlBlock("begin :result := null; end;")
		Optional<PlsqlJson> none();
	}

	interface RefusedBlocks {
		@PlsqlBlock("begin raise_application_error(-20001, 'the block ran'); :result := json_value(:doc, '$.a'); end;")
		String parameter(PlsqlJson doc);

		@PlsqlBlock("begin raise_application_error(-20001, 'the block ran'); :result := null; end;")
		PlsqlJson result();
	}

	@Test
	@DisplayName("in a block, a parameter and :result are Oracle's JSON type, both ways")
	void block_binds_json() {
		assumeTrue(blockCarriesJson(), "a block binds Oracle's JSON type from 21c on, with driver 21 or later");
		Blocks blocks = pkg(Blocks.class);
		PlsqlJson sent = PlsqlJson.of("{\"sku\":\"MOUSE-81\",\"price\":24.90}");

		assertThat(blocks.echo(sent)).isEqualTo(sent);
		assertThat(blocks.skuOf(sent)).isEqualTo("MOUSE-81");
		assertThat(blocks.made("MOUSE-81")).isEqualTo(PlsqlJson.of("{\"sku\":\"MOUSE-81\"}"));
		assertThat(blocks.echo(PlsqlJson.of("{\"text\":\"" + "x".repeat(100_000) + "\"}")).map().get("text")).asString()
				.hasSize(100_000);
	}

	@Test
	@DisplayName("and a null both ways")
	void block_binds_null() {
		assumeTrue(blockCarriesJson(), "a block binds Oracle's JSON type from 21c on, with driver 21 or later");
		Blocks blocks = pkg(Blocks.class);

		assertThat(blocks.nullness(null)).isEqualTo("null");
		assertThat(blocks.echo(null)).isNull();
		assertThat(blocks.none()).isEmpty();
	}

	@Test
	@DisplayName("on 19c, or with driver 19, it is refused before the call, pointing at a String")
	void block_refused_without_the_json_type() {
		assumeTrue(!blockCarriesJson(), "refused only on 19c, or with driver 19");
		RefusedBlocks blocks = pkg(RefusedBlocks.class);

		assertThatThrownBy(() -> blocks.parameter(PlsqlJson.of("{\"a\":1}")))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("parameter doc is a PlsqlJson")
				.hasMessageContaining(DATABASE_MAJOR_VERSION < 21 ? "Oracle " + DATABASE_MAJOR_VERSION : "driver 19")
				.hasMessageContaining("String")
				.hasMessageNotContaining("the block ran");
		assertThatThrownBy(() -> blocks.parameter(null))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("parameter doc is a PlsqlJson");
		assertThatThrownBy(blocks::result)
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining(":result is a PlsqlJson")
				.hasMessageContaining("String")
				.hasMessageNotContaining("the block ran");
	}

	@Test
	@DisplayName("and refused by validate too, both of them, as on the first call (#338)")
	void block_refused_by_validate_without_the_json_type() {
		assumeTrue(!blockCarriesJson(), "refused only on 19c, or with driver 19");

		assertThatThrownBy(() -> PlsqlPackages.validate(pkg(RefusedBlocks.class)))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("2 methods of " + RefusedBlocks.class.getName())
				.hasMessageContaining("parameter(PlsqlJson): parameter doc is a PlsqlJson")
				.hasMessageContaining("result(): :result is a PlsqlJson");
	}

	// ---- through a converter of the application's own

	record Order(String sku) {
	}

	public static class OrderAsJson implements PlsqlConverter<Order, PlsqlJson> {
		@Override
		public PlsqlJson toDatabase(Order value) {
			return PlsqlJson.of(Map.of("sku", value.sku()));
		}

		@Override
		public Order fromDatabase(PlsqlJson value) {
			return new Order((String) value.map().get("sku"));
		}
	}

	@PlsqlPackage("FIXTURE_JSON_TEXT")
	interface Orders {
		@PlsqlRoutine("ECHO_CLOB")
		@PlsqlConvert(OrderAsJson.class)
		Order echo(@PlsqlConvert(OrderAsJson.class) Order pDoc);
	}

	@Test
	@DisplayName("a converter whose database type is PlsqlJson")
	void converter_to_plsql_json() {
		assertThat(pkg(Orders.class).echo(new Order("MOUSE-81"))).isEqualTo(new Order("MOUSE-81"));
	}

	// ---- the documentation's examples

	// snippet: types/plsql-json
	@PlsqlPackage("FIXTURE_JSON")
	interface Orders21c {
		PlsqlJson echo(PlsqlJson pDoc);       // FUNCTION echo(p_doc JSON) RETURN JSON
	}

	@PlsqlPackage("FIXTURE_JSON_TEXT")
	interface Orders19c {
		@PlsqlRoutine("ECHO_CLOB")
		PlsqlJson echo(PlsqlJson pDoc);       // FUNCTION echo_clob(p_doc CLOB) RETURN CLOB
	}
	// end-snippet

	// snippet: blocks/plsql-json
	public interface OrderBlocks {
		@PlsqlBlock("begin :result := json_value(:doc, '$.sku'); end;")
		String skuOf(PlsqlJson doc);

		@PlsqlBlock("begin :result := json_object('sku' value :sku returning json); end;")
		PlsqlJson orderOf(String sku);
	}
	// end-snippet

	@Test
	@DisplayName("the documentation's example of a routine")
	void documented_routine() {
		assumeJsonType();
		Orders21c orders = pkg(Orders21c.class);

		// snippet: types/plsql-json-use
		PlsqlJson order = PlsqlJson.of("{\"id\": 7, \"total\": 24.90}");

		PlsqlJson back = orders.echo(order);
		String text = back.text();                 // {"id":7,"total":24.9}, as the database wrote it
		Object total = back.map().get("total");    // BigDecimal 24.9
		boolean same = back.equals(order);         // true: equal by the document
		// end-snippet
		assertThat(text).isEqualTo("{\"id\":7,\"total\":24.9}");
		assertThat(total).isEqualTo(new BigDecimal("24.9"));
		assertThat(same).isTrue();
		assertThat(pkg(Orders19c.class).echo(order).text()).isEqualTo("{\"id\": 7, \"total\": 24.90}");
	}

	// snippet: types/json-text
	@PlsqlPackage("FIXTURE_JSON")
	interface Texts {
		String echo(String pDoc);             // FUNCTION echo(p_doc JSON) RETURN JSON
	}
	// end-snippet

	@Test
	@DisplayName("the documentation's example of the text")
	void documented_text() {
		assumeJsonType();
		Texts json = pkg(Texts.class);

		// snippet: types/json-text-use
		String back = json.echo("{ \"b\" : 2.50 }");   // {"b":2.5}: Oracle's text, not yours
		// end-snippet
		assertThat(back).isEqualTo("{\"b\":2.5}");
	}

	@Test
	@DisplayName("the documentation's example of value(type)")
	void documented_value() {
		// snippet: types/plsql-json-value
		int count = PlsqlJson.of("42").value(Integer.class);            // 42, converted exactly
		String sku = PlsqlJson.of("\"MOUSE-81\"").value(String.class);  // MOUSE-81, without the quotes
		Object any = PlsqlJson.of("[1, 2]").value();                    // a List of BigDecimal
		// end-snippet
		assertThat(count).isEqualTo(42);
		assertThat(sku).isEqualTo("MOUSE-81");
		assertThat(any).isEqualTo(List.of(new BigDecimal("1"), new BigDecimal("2")));
		assertThatThrownBy(() -> PlsqlJson.of("42.5").value(Integer.class)).isInstanceOf(IllegalStateException.class);
	}

	// snippet: types/plsql-json-rows
	record Label(BigDecimal id, PlsqlJson doc, PlsqlJson big) {   // VARCHAR2 and CLOB columns
	}

	@PlsqlPackage("FIXTURE_JSON_TEXT")
	interface Labels {
		List<Label> rows();
	}
	// end-snippet

	@Test
	@DisplayName("the documentation's example of a cursor of JSON kept as text")
	void documented_rows() {
		List<Label> labels = pkg(Labels.class).rows();

		assertThat(labels.get(0).doc().map()).containsEntry("name", "one");
		assertThat(labels.get(0).big().list()).hasSize(2);
		assertThat(labels.get(1).doc()).isNull();
	}

	// snippet: types/plsql-json-converter
	public static class OrderJson implements PlsqlConverter<Order, PlsqlJson> {

		private static final tools.jackson.databind.json.JsonMapper JSON =
				tools.jackson.databind.json.JsonMapper.builder().build();

		@Override
		public PlsqlJson toDatabase(Order order) {
			return order == null ? null : PlsqlJson.of(JSON.writeValueAsString(order));
		}

		@Override
		public Order fromDatabase(PlsqlJson json) {
			return json == null ? null : JSON.readValue(json.text(), Order.class);
		}
	}
	// end-snippet

	@PlsqlPackage("FIXTURE_JSON_TEXT")
	interface JacksonOrders {
		// snippet: types/plsql-json-converter-use
		@PlsqlRoutine("ECHO_CLOB")                          // a CLOB, as on 19c; a JSON argument works the same
		@PlsqlConvert(OrderJson.class)
		Order echo(@PlsqlConvert(OrderJson.class) Order pDoc);
		// end-snippet
	}

	@Test
	@DisplayName("the documentation's converter, with Jackson")
	void documented_converter() {
		assertThat(pkg(JacksonOrders.class).echo(new Order("MOUSE-81"))).isEqualTo(new Order("MOUSE-81"));
		assertThat(pkg(JacksonOrders.class).echo(null)).isNull();
	}

	@PlsqlPackage("FIXTURE_JSON_TEXT")
	interface MapInText {
		@PlsqlRoutine("ECHO_VARCHAR")
		String echo(Map<String, Object> pDoc);

		@PlsqlRoutine("ECHO_CLOB")
		String echo(List<Object> pDoc);
	}

	@Test
	@DisplayName("a Map or a List does not fit a VARCHAR2 or a CLOB, which does not say it is JSON: refused, pointing at PlsqlJson")
	void map_does_not_fit_text() {
		assertThatThrownBy(() -> pkg(MapInText.class).echo(Map.of("a", 1)))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("ECHO_VARCHAR is a VARCHAR2")
				.hasMessageContaining("declare PlsqlJson");
		assertThatThrownBy(() -> pkg(MapInText.class).echo(List.of(1)))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("ECHO_CLOB is a CLOB")
				.hasMessageContaining("declare PlsqlJson");
	}

	@Test
	@DisplayName("the documentation's example of a block")
	void documented_block() {
		assumeTrue(blockCarriesJson(), "a block binds Oracle's JSON type from 21c on, with driver 21 or later");
		OrderBlocks blocks = pkg(OrderBlocks.class);

		assertThat(blocks.skuOf(PlsqlJson.of("{\"sku\":\"MOUSE-81\"}"))).isEqualTo("MOUSE-81");
		assertThat(blocks.orderOf("MOUSE-81").map()).containsEntry("sku", "MOUSE-81");
	}

	@Test
	@DisplayName("validate takes a PlsqlJson where it binds")
	void validates() {
		PlsqlPackages.validate(pkg(AsText.class));
		if (DATABASE_MAJOR_VERSION >= 21) {
			PlsqlPackages.validate(pkg(Documents.class));
		}
	}
}
