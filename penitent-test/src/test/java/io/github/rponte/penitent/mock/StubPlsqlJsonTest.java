package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.any;
import static io.github.rponte.penitent.mock.PlsqlMocks.doNothing;
import static io.github.rponte.penitent.mock.PlsqlMocks.eq;
import static io.github.rponte.penitent.mock.PlsqlMocks.inOut;
import static io.github.rponte.penitent.mock.PlsqlMocks.isNull;
import static io.github.rponte.penitent.mock.PlsqlMocks.never;
import static io.github.rponte.penitent.mock.PlsqlMocks.out;
import static io.github.rponte.penitent.mock.PlsqlMocks.times;
import static io.github.rponte.penitent.mock.PlsqlMocks.verify;
import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.math.BigDecimal;
import java.util.Map;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.convert.PlsqlConvert;
import io.github.rponte.penitent.convert.PlsqlConverter;
import io.github.rponte.penitent.exception.PlsqlRoutineRaisedException;
import io.github.rponte.penitent.json.PlsqlJson;

/**
 * Stubs and {@code verify} with a {@link PlsqlJson} (#325): with Oracle's {@code JSON}, from 21c on, as a
 * {@code String} or a {@code Map} is; and with a {@code VARCHAR2} or a {@code CLOB}, as JSON lives on 19c, where the
 * type says that the text is JSON, so that a {@code PlsqlJson} matches by document, as {@link PlsqlJson#equals} does,
 * and a {@code String} keeps matching by text.
 */
class StubPlsqlJsonTest {

	@PlsqlPackage("FREIGHT_DOCS")
	interface Docs {
		PlsqlJson quoteOf(PlsqlJson pOrder);

		void labelOf(PlsqlJson pOrder, PlsqlOut<PlsqlJson> pLabel);

		void wrapDoc(PlsqlOut<PlsqlJson> pDoc);

		String describeQuote(PlsqlJson pOrder);
	}

	@PlsqlPackage("FREIGHT_JSON_TEXT")
	interface TextDocs {
		PlsqlJson quoteText(PlsqlJson pOrder);

		@PlsqlRoutine("QUOTE_TEXT")
		String quoteString(String pOrder);

		PlsqlJson quoteClob(PlsqlJson pOrder);

		PlsqlJson quoteNational(PlsqlJson pOrder);

		void wrapText(PlsqlOut<PlsqlJson> pDoc);

		@PlsqlRoutine("QUOTE_TEXT")
		String quoteOrder(@PlsqlConvert(OrderConverter.class) Order pOrder);

		@PlsqlRoutine("WRAP_TEXT")
		void wrapOrder(@PlsqlConvert(OrderConverter.class) PlsqlOut<Order> pDoc);
	}

	record Order(String sku, BigDecimal price) {
	}

	/** An order kept as a JSON document, in a VARCHAR2: its database type says that the text is JSON. */
	public static class OrderConverter implements PlsqlConverter<Order, PlsqlJson> {
		@Override
		public PlsqlJson toDatabase(Order value) {
			if (value == null) {
				return null;
			}
			Map<String, Object> document = new java.util.LinkedHashMap<>();
			document.put("sku", value.sku());
			document.put("price", value.price());
			return PlsqlJson.of(document);
		}

		@Override
		public Order fromDatabase(PlsqlJson value) {
			return value == null ? null
					: new Order((String) value.map().get("sku"), (BigDecimal) value.map().get("price"));
		}
	}

	private static DataSource dataSource;

	private PlsqlMocks mocks;

	@BeforeAll
	static void startDatabase() {
		dataSource = PlsqlMocks.wrap(TestDatabase.pool());
	}

	@BeforeEach
	void begin() {
		mocks = PlsqlMocks.on(dataSource);
		mocks.begin();
	}

	@AfterEach
	void end() {
		if (mocks != null) {
			mocks.end();
		}
	}

	private Docs docs() throws Exception {
		try (var connection = TestDatabase.pool().getConnection()) {
			assumeTrue(connection.getMetaData().getDatabaseMajorVersion() >= 21, "the JSON type exists only from 21c on");
		}
		return PlsqlPackages.create(Docs.class, dataSource);
	}

	private TextDocs textDocs() {
		return PlsqlPackages.create(TextDocs.class, dataSource);
	}

	/** Oracle 11.2, whose PL/SQL has no JSON: a stub refuses to match a document, and verify compares it in Java (#707). */
	private static boolean legacy() {
		try (var connection = TestDatabase.pool().getConnection()) {
			return connection.getMetaData().getDatabaseMajorVersion() < 12;
		} catch (java.sql.SQLException e) {
			throw new IllegalStateException(e);
		}
	}

	private static void byDocumentInStubs() {
		assumeFalse(legacy(), "a stub matches a document from Oracle 12.2 on: see the tests of 11.2 below (#707)");
	}

	// ---------------------------------------------------------------- Oracle's JSON

	@Test
	@DisplayName("JSON: a stub returns a PlsqlJson, and null for SQL NULL")
	void json_returns_a_document() throws Exception {
		Docs docs = docs();
		Docs mock = mocks.mock(Docs.class);
		when(mock.quoteOf(PlsqlJson.of("{\"id\":1}"))).thenReturn(PlsqlJson.of("{ \"total\" : 24.90 }"));
		when(mock.quoteOf(PlsqlJson.of("{\"id\":2}"))).thenReturn(null);

		assertThat(docs.quoteOf(PlsqlJson.of("{\"id\":1}"))).isEqualTo(PlsqlJson.of("{\"total\":24.9}"));
		assertThat(docs.quoteOf(PlsqlJson.of("{\"id\":2}"))).isNull();
	}

	@Test
	@DisplayName("JSON: a stub matches a PlsqlJson by document, and isNull() is SQL NULL, apart from the JSON null")
	void json_matches_by_document() throws Exception {
		Docs docs = docs();
		Docs mock = mocks.mock(Docs.class);
		when(mock.quoteOf(PlsqlJson.of("{\"a\":1,\"b\":[1,2]}"))).thenReturn(PlsqlJson.of("\"hit\""));
		when(mock.quoteOf(isNull())).thenReturn(PlsqlJson.of("\"sql null\""));
		when(mock.quoteOf(PlsqlJson.of("null"))).thenReturn(PlsqlJson.of("\"json null\""));

		assertThat(docs.quoteOf(PlsqlJson.of("{ \"b\" : [1, 2], \"a\" : 1.0 }")).value()).isEqualTo("hit");
		assertThat(docs.quoteOf(null).value()).isEqualTo("sql null");
		assertThat(docs.quoteOf(PlsqlJson.of("null")).value()).isEqualTo("json null");
		assertThatThrownBy(() -> docs.quoteOf(PlsqlJson.of("{\"a\":1,\"b\":[2,1]}")))
				.isInstanceOf(PlsqlRoutineRaisedException.class)
				.hasMessageContaining("no stub matches the arguments");
	}

	@Test
	@DisplayName("JSON: PL/SQL calling the stubbed function gets the stubbed document")
	void json_called_from_plsql() throws Exception {
		Docs docs = docs();
		when(mocks.mock(Docs.class).quoteOf(any())).thenReturn(PlsqlJson.of("{\"total\":1}"));

		assertThat(docs.describeQuote(PlsqlJson.of("{}"))).isEqualTo("{\"total\":1}");
	}

	@Test
	@DisplayName("JSON: a stub sets a PlsqlJson OUT and IN OUT, matching the IN OUT by the document that came in")
	void json_out_and_in_out() throws Exception {
		Docs docs = docs();
		Docs mock = mocks.mock(Docs.class);
		doNothing().when(mock).labelOf(eq(PlsqlJson.of("{}")), out(PlsqlJson.of("{\"label\":\"A\"}")));
		doNothing().when(mock).wrapDoc(inOut(PlsqlJson.of("{\"b\":[1,2],\"a\":1}"), PlsqlJson.of("{\"matched\":true}")));

		PlsqlOut<PlsqlJson> label = new PlsqlOut<>();
		docs.labelOf(PlsqlJson.of("{ }"), label);
		assertThat(label.get()).isEqualTo(PlsqlJson.of("{\"label\":\"A\"}"));
		PlsqlOut<PlsqlJson> doc = PlsqlOut.of(PlsqlJson.of("{ \"a\" : 1.0, \"b\" : [1, 2] }"));
		docs.wrapDoc(doc);
		assertThat(doc.get().map()).isEqualTo(Map.of("matched", true));

		verify(mock).wrapDoc(PlsqlOut.of(PlsqlJson.of("{\"a\":1,\"b\":[1,2]}")));
		verify(mock, never()).wrapDoc(PlsqlOut.of(PlsqlJson.of("{\"a\":1,\"b\":[2,1]}")));
	}

	@Test
	@DisplayName("JSON: verify counts a PlsqlJson by document, and SQL NULL apart from the JSON null")
	void json_verify_by_document() throws Exception {
		Docs docs = docs();
		Docs mock = mocks.mock(Docs.class);
		when(mock.quoteOf(any())).thenReturn(PlsqlJson.of("{}"));
		docs.quoteOf(PlsqlJson.of("{\"b\":2,\"a\":1}"));
		docs.quoteOf(PlsqlJson.of("{ \"a\" : 1.0, \"b\" : 2 }"));
		docs.quoteOf(PlsqlJson.of("42"));
		docs.quoteOf(null);
		docs.quoteOf(PlsqlJson.of("null"));

		verify(mock, times(2)).quoteOf(PlsqlJson.of("{\"a\":1,\"b\":2}"));
		verify(mock).quoteOf(PlsqlJson.of("42.0"));
		verify(mock).quoteOf(isNull());
		verify(mock).quoteOf(PlsqlJson.of("null"));
		verify(mock, never()).quoteOf(PlsqlJson.of("{\"a\":2}"));
	}

	// ---------------------------------------------------------------- JSON kept as text

	@Test
	@DisplayName("text: a stub returns a PlsqlJson as its text, from a VARCHAR2 and from a CLOB")
	void text_returns_a_document() {
		TextDocs docs = textDocs();
		TextDocs mock = mocks.mock(TextDocs.class);
		when(mock.quoteText(any())).thenReturn(PlsqlJson.of("{\"total\":24.90}"));
		when(mock.quoteClob(any())).thenReturn(PlsqlJson.of("[1,2]"));

		PlsqlJson quote = docs.quoteText(PlsqlJson.of("{}"));
		assertThat(quote.text()).isEqualTo("{\"total\":24.90}");
		assertThat(quote.map()).isEqualTo(Map.of("total", new BigDecimal("24.9")));
		assertThat(docs.quoteClob(PlsqlJson.of("{}"))).isEqualTo(PlsqlJson.of("[1,2]"));
	}

	@Test
	@DisplayName("text: a stub matches a PlsqlJson by document, a VARCHAR2 and a CLOB alike, and isNull() is SQL NULL")
	void text_matches_by_document() {
		byDocumentInStubs();
		TextDocs docs = textDocs();
		TextDocs mock = mocks.mock(TextDocs.class);
		when(mock.quoteText(PlsqlJson.of("{\"a\":1,\"b\":[1,2]}"))).thenReturn(PlsqlJson.of("\"hit\""));
		when(mock.quoteText(isNull())).thenReturn(PlsqlJson.of("\"sql null\""));
		when(mock.quoteClob(PlsqlJson.of("{\"a\":1}"))).thenReturn(PlsqlJson.of("\"clob hit\""));

		assertThat(docs.quoteText(PlsqlJson.of("{ \"b\" : [1, 2], \"a\" : 1.0 }")).value()).isEqualTo("hit");
		assertThat(docs.quoteText(null).value()).isEqualTo("sql null");
		assertThat(docs.quoteClob(PlsqlJson.of("{ \"a\" : 1.00 }")).value()).isEqualTo("clob hit");
		assertThatThrownBy(() -> docs.quoteText(PlsqlJson.of("{\"a\":1,\"b\":[2,1]}")))
				.isInstanceOf(PlsqlRoutineRaisedException.class)
				.hasMessageContaining("no stub matches the arguments");
	}

	@Test
	@DisplayName("text: a String keeps matching by text, the spacing counting")
	void text_string_matches_by_text() {
		TextDocs docs = textDocs();
		TextDocs mock = mocks.mock(TextDocs.class);
		when(mock.quoteString("{\"a\":1}")).thenReturn("hit");

		assertThat(docs.quoteString("{\"a\":1}")).isEqualTo("hit");
		assertThatThrownBy(() -> docs.quoteString("{ \"a\" : 1 }"))
				.isInstanceOf(PlsqlRoutineRaisedException.class)
				.hasMessageContaining("no stub matches the arguments");
	}

	@Test
	@DisplayName("text: a stub sets a PlsqlJson IN OUT, matching it by the document that came in")
	void text_in_out() {
		byDocumentInStubs();
		TextDocs docs = textDocs();
		TextDocs mock = mocks.mock(TextDocs.class);
		doNothing().when(mock).wrapText(inOut(PlsqlJson.of("{\"a\":1}"), PlsqlJson.of("{\"matched\":true}")));

		PlsqlOut<PlsqlJson> doc = PlsqlOut.of(PlsqlJson.of("{ \"a\" : 1.0 }"));
		docs.wrapText(doc);
		assertThat(doc.get()).isEqualTo(PlsqlJson.of("{\"matched\":true}"));
		verify(mock).wrapText(PlsqlOut.of(PlsqlJson.of("{\"a\":1}")));
	}

	@Test
	@DisplayName("text: verify counts a PlsqlJson by document, a VARCHAR2 and a CLOB alike")
	void text_verify_by_document() {
		TextDocs docs = textDocs();
		TextDocs mock = mocks.mock(TextDocs.class);
		when(mock.quoteText(any())).thenReturn(PlsqlJson.of("{}"));
		when(mock.quoteClob(any())).thenReturn(PlsqlJson.of("{}"));
		docs.quoteText(PlsqlJson.of("{\"b\":2,\"a\":1}"));
		docs.quoteText(PlsqlJson.of("{ \"a\" : 1.0, \"b\" : 2 }"));
		docs.quoteText(null);
		docs.quoteClob(PlsqlJson.of("[1, 2]"));

		verify(mock, times(2)).quoteText(PlsqlJson.of("{\"a\":1,\"b\":2}"));
		verify(mock).quoteText(isNull());
		verify(mock, never()).quoteText(PlsqlJson.of("{\"a\":2}"));
		verify(mock).quoteClob(PlsqlJson.of("[1,2]"));
		verify(mock, never()).quoteClob(PlsqlJson.of("[2,1]"));
	}

	@Test
	@DisplayName("text: a character beyond ASCII, raw or escaped, and lax syntax, from a String, match by document, in"
			+ " a stub and in verify alike, on every version (#345)")
	void text_beyond_ascii_and_lax() {
		byDocumentInStubs();
		TextDocs docs = textDocs();
		TextDocs mock = mocks.mock(TextDocs.class);
		when(mock.quoteText(PlsqlJson.of("{\"a\":\"\\u00e7\"}"))).thenReturn(PlsqlJson.of("\"escaped\""));
		when(mock.quoteText(PlsqlJson.of("{\"b\":1}"))).thenReturn(PlsqlJson.of("\"lax\""));

		assertThat(docs.quoteText(PlsqlJson.of("{ \"a\" : \"ç\" }")).value()).isEqualTo("escaped");
		assertThat(docs.quoteString("{b:1.0}")).isEqualTo("\"lax\"");
		assertThatThrownBy(() -> docs.quoteText(PlsqlJson.of("{\"a\":\"c\"}")))
				.isInstanceOf(PlsqlRoutineRaisedException.class)
				.hasMessageContaining("no stub matches the arguments");

		verify(mock).quoteText(PlsqlJson.of("{\"a\":\"ç\"}"));
		verify(mock).quoteText(PlsqlJson.of("{\"a\":\"\\u00e7\"}"));
		verify(mock).quoteText(PlsqlJson.of("{\"a\":\"c\"}"));
		verify(mock, never()).quoteText(PlsqlJson.of("{\"a\":\"ã\"}"));
		verify(mock).quoteText(PlsqlJson.of("{\"b\":1}"));
	}

	@Test
	@DisplayName("text: two long strings, the same but for the last character, are two documents, in a stub and in"
			+ " verify, in an object and in an array (#381)")
	void text_long_strings() {
		byDocumentInStubs();
		TextDocs docs = textDocs();
		TextDocs mock = mocks.mock(TextDocs.class);
		String text = "x".repeat(600);
		String other = "x".repeat(599) + "y";
		when(mock.quoteClob(PlsqlJson.of("{\"a\":\"" + text + "\",\"b\":[\"" + text + "\"]}")))
				.thenReturn(PlsqlJson.of("\"hit\""));

		assertThat(docs.quoteClob(PlsqlJson.of("{\"b\":[\"" + text + "\"],\"a\":\"" + text + "\"}")).value())
				.isEqualTo("hit");
		assertThatThrownBy(() -> docs.quoteClob(PlsqlJson.of("{\"a\":\"" + other + "\",\"b\":[\"" + text + "\"]}")))
				.isInstanceOf(PlsqlRoutineRaisedException.class)
				.hasMessageContaining("no stub matches the arguments");
		assertThatThrownBy(() -> docs.quoteClob(PlsqlJson.of("{\"a\":\"" + text + "\",\"b\":[\"" + other + "\"]}")))
				.isInstanceOf(PlsqlRoutineRaisedException.class)
				.hasMessageContaining("no stub matches the arguments");

		verify(mock).quoteClob(PlsqlJson.of("{\"a\":\"" + text + "\",\"b\":[\"" + text + "\"]}"));
		verify(mock).quoteClob(PlsqlJson.of("{\"a\":\"" + other + "\",\"b\":[\"" + text + "\"]}"));
		verify(mock).quoteClob(PlsqlJson.of("{\"a\":\"" + text + "\",\"b\":[\"" + other + "\"]}"));
		verify(mock, never()).quoteClob(PlsqlJson.of("{\"a\":\"" + other + "\",\"b\":[\"" + other + "\"]}"));
	}

	@Test
	@DisplayName("text: a text that is not JSON matches no PlsqlJson, in a stub and in verify, rather than failing")
	void text_not_json_matches_no_document() {
		byDocumentInStubs();
		TextDocs docs = textDocs();
		TextDocs mock = mocks.mock(TextDocs.class);
		when(mock.quoteText(PlsqlJson.of("{\"a\":1}"))).thenReturn(PlsqlJson.of("\"hit\""));

		assertThatThrownBy(() -> docs.quoteString("not json"))
				.isInstanceOf(PlsqlRoutineRaisedException.class)
				.hasMessageContaining("no stub matches the arguments [\"not json\"]");
		verify(mock, never()).quoteText(PlsqlJson.of("{\"a\":1}"));
		verify(mock, never()).quoteText(PlsqlJson.of("\"not json\""));
		verify(mock).quoteString("not json");
	}

	@Test
	@DisplayName("text: an NVARCHAR2 matches a PlsqlJson by document in a stub; verify, which the calls give no text"
			+ " there, refuses it")
	void national_text() {
		byDocumentInStubs();
		TextDocs docs = textDocs();
		TextDocs mock = mocks.mock(TextDocs.class);
		when(mock.quoteNational(PlsqlJson.of("{\"a\":\"ç\"}"))).thenReturn(PlsqlJson.of("\"hit\""));

		assertThat(docs.quoteNational(PlsqlJson.of("{ \"a\" : \"ç\" }")).value()).isEqualTo("hit");
		assertThatThrownBy(() -> verify(mock).quoteNational(PlsqlJson.of("{\"a\":\"ç\"}")))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("verify does not match a JSON document in P_ORDER, a NVARCHAR2");
		verify(mock).quoteNational(any());
	}

	@Test
	@DisplayName("the example of the testing page")
	void documented_example() {
		byDocumentInStubs();
		TextDocs docs = textDocs();
		TextDocs mock = mocks.mock(TextDocs.class);
		// snippet: testing/plsql-json
		// QUOTE_TEXT takes and returns a VARCHAR2: a PlsqlJson matches by document, { "id" : 7.0 } too
		when(mock.quoteText(PlsqlJson.of("{\"id\":7}"))).thenReturn(PlsqlJson.of("{\"total\":24.9}"));
		// end-snippet
		assertThat(docs.quoteText(PlsqlJson.of("{ \"id\" : 7.0 }")).map()).containsEntry("total", new BigDecimal("24.9"));
		// snippet: testing/plsql-json-verify
		verify(mock).quoteText(PlsqlJson.of("{\"id\":7}"));
		// a String matches the text as it came, spacing included
		verify(mock).quoteString("{ \"id\" : 7.0 }");
		// end-snippet
	}

	@Test
	@DisplayName("text: a converter whose database type is PlsqlJson matches by document, in a stub and in verify, as a"
			+ " PlsqlJson does")
	void converter_to_a_document() {
		byDocumentInStubs();
		TextDocs docs = textDocs();
		TextDocs mock = mocks.mock(TextDocs.class);
		when(mock.quoteOrder(new Order("MOUSE-81", new BigDecimal("24.90")))).thenReturn("hit");

		// the converter writes 24.9 where the stub's order wrote 24.90; a String, another spacing
		assertThat(docs.quoteOrder(new Order("MOUSE-81", new BigDecimal("24.9")))).isEqualTo("hit");
		assertThat(docs.quoteString("{ \"price\" : 24.9, \"sku\" : \"MOUSE-81\" }")).isEqualTo("hit");
		assertThatThrownBy(() -> docs.quoteOrder(new Order("MOUSE-81", new BigDecimal("25"))))
				.isInstanceOf(PlsqlRoutineRaisedException.class)
				.hasMessageContaining("no stub matches the arguments");

		verify(mock, times(2)).quoteOrder(new Order("MOUSE-81", new BigDecimal("24.90")));
		verify(mock, never()).quoteOrder(new Order("MOUSE-81", new BigDecimal("24.91")));
	}

	@Test
	@DisplayName("text: a converter whose database type is PlsqlJson, in an IN OUT, matches what came in by document")
	void converter_to_a_document_in_out() {
		byDocumentInStubs();
		TextDocs docs = textDocs();
		TextDocs mock = mocks.mock(TextDocs.class);
		doNothing().when(mock).wrapOrder(inOut(new Order("A", new BigDecimal("1.0")), new Order("B", BigDecimal.TEN)));

		PlsqlOut<Order> order = PlsqlOut.of(new Order("A", BigDecimal.ONE));
		docs.wrapOrder(order);
		assertThat(order.get()).isEqualTo(new Order("B", BigDecimal.TEN));
		verify(mock).wrapOrder(PlsqlOut.of(new Order("A", new BigDecimal("1.00"))));
	}

	// ---------------------------------------------------------------- Oracle 11.2 (#707)

	@Test
	@DisplayName("11.2: a stub refuses to match a PlsqlJson, a converter's document and an IN OUT's alike, naming the"
			+ " ways around it")
	void legacy_stub_refuses_a_document() {
		assumeTrue(legacy(), "Oracle 11.2 only");
		TextDocs mock = mocks.mock(TextDocs.class);
		assertThatThrownBy(() -> when(mock.quoteText(PlsqlJson.of("{\"a\":1}"))).thenReturn(PlsqlJson.of("{}")))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("QUOTE_TEXT: a stub does not match a JSON document in P_ORDER on Oracle 11.2")
				.hasMessageContaining("give it any() in the stub and verify(eq(...)) after")
				.hasMessageContaining("tell the stubs apart by the other arguments")
				.hasMessageContaining("declare the parameter String in an interface for the mocks")
				.hasMessageContaining("From Oracle 12.2 on");
		assertThatThrownBy(() -> when(mock.quoteOrder(new Order("A", BigDecimal.ONE))).thenReturn("hit"))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("a stub does not match a JSON document in P_ORDER on Oracle 11.2");
		assertThatThrownBy(() -> doNothing().when(mock).wrapText(inOut(PlsqlJson.of("{\"a\":1}"), PlsqlJson.of("{}"))))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("a stub does not match a JSON document in P_DOC on Oracle 11.2");
	}

	@Test
	@DisplayName("11.2: verify compares a PlsqlJson in Java, by document, a character beyond ASCII, a long string, a"
			+ " converter's document and an IN OUT's alike")
	void legacy_verify_in_java() {
		assumeTrue(legacy(), "Oracle 11.2 only");
		TextDocs docs = textDocs();
		TextDocs mock = mocks.mock(TextDocs.class);
		when(mock.quoteText(any())).thenReturn(PlsqlJson.of("{}"));
		when(mock.quoteClob(any())).thenReturn(PlsqlJson.of("{}"));
		// QUOTE_ORDER is QUOTE_TEXT too, whose stub above answers it
		doNothing().when(mock).wrapText(any());
		String text = "x".repeat(600);
		docs.quoteText(PlsqlJson.of("{ \"a\" : \"\u00e7\" }"));
		docs.quoteClob(PlsqlJson.of("{\"b\":[\"" + text + "\"],\"a\":\"" + text + "\"}"));
		docs.quoteOrder(new Order("MOUSE-81", new BigDecimal("24.9")));
		PlsqlOut<PlsqlJson> doc = PlsqlOut.of(PlsqlJson.of("{ \"a\" : 1.0 }"));
		docs.wrapText(doc);

		verify(mock).quoteText(PlsqlJson.of("{\"a\":\"\\u00e7\"}"));
		verify(mock, never()).quoteText(PlsqlJson.of("{\"a\":\"c\"}"));
		verify(mock).quoteClob(PlsqlJson.of("{\"a\":\"" + text + "\",\"b\":[\"" + text + "\"]}"));
		verify(mock, never()).quoteClob(PlsqlJson.of("{\"a\":\"" + text.substring(1) + "y\",\"b\":[\"" + text
				+ "\"]}"));
		verify(mock).quoteOrder(new Order("MOUSE-81", new BigDecimal("24.90")));
		verify(mock).wrapText(PlsqlOut.of(PlsqlJson.of("{\"a\":1}")));
	}

	@Test
	@DisplayName("11.2: verify refuses a call's text the driver's JSON parser does not read, lax syntax or no JSON,"
			+ " which Oracle 12.2 and later compare; any() counts it")
	void legacy_verify_refuses_what_java_does_not_read() {
		assumeTrue(legacy(), "Oracle 11.2 only");
		TextDocs docs = textDocs();
		TextDocs mock = mocks.mock(TextDocs.class);
		when(mock.quoteText(any())).thenReturn(PlsqlJson.of("{}"));
		docs.quoteString("{b:1.0}");

		assertThatThrownBy(() -> verify(mock).quoteText(PlsqlJson.of("{\"b\":1}")))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("QUOTE_TEXT: verify does not tell whether a call's P_ORDER is the JSON document"
						+ " expected on Oracle 11.2")
				.hasMessageContaining("give it any(), or compare it on Oracle 12.2 or later");
		verify(mock).quoteText(any());
	}
}
