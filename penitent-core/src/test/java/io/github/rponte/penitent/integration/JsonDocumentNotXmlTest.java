package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.json.PlsqlJson;

/**
 * A JSON document in Java, a {@code Map}, a {@code List} or a {@code PlsqlJson}, is refused as JSON, not as XML (#437):
 * it went to an {@code XMLTYPE} version or parameter, and the refusal spoke of XML, on every version, and of
 * {@code DBMS_AQ.ENQUEUE}'s {@code XMLTYPE} version on 12.2, which has no JSON one. The refusal says which Oracle has the
 * JSON type, and how a {@code PlsqlJson} goes as text.
 */
class JsonDocumentNotXmlTest extends OracleIntegrationTest {

	@PlsqlPackage("FIXTURE_JSON_NOT_XML")
	interface NotXml {
		@PlsqlRoutine("XML_OR_RAW")
		String overloadMap(Map<String, Object> p);

		@PlsqlRoutine("XML_OR_RAW")
		String overloadList(List<Object> p);

		@PlsqlRoutine("XML_OR_RAW")
		String overloadJson(PlsqlJson p);

		@PlsqlRoutine("XML_OR_RAW")
		String overloadBytes(byte[] p);

		@PlsqlRoutine("ONLY_XML")
		String onlyXmlMap(Map<String, Object> p);

		@PlsqlRoutine("ONLY_XML")
		String onlyXmlText(String p);

		@PlsqlRoutine("ONLY_CLOB")
		String onlyClobJson(PlsqlJson p);

		@PlsqlRoutine("TABLE_OR_RAW")
		String tableList(List<Long> p);
	}

	@PlsqlPackage("DBMS_AQ")
	interface AqJson {
		@PlsqlRoutine("ENQUEUE")
		void enqueueMap(String queueName, OverloadsWithTypesNotSentTest.EnqueueOptions enqueueOptions,
				OverloadsWithTypesNotSentTest.MessageProperties19 messageProperties, Map<String, Object> payload,
				PlsqlOut<byte[]> msgid);
	}

	private final NotXml notXml = pkg(NotXml.class);

	/** What the refusal says of the JSON type on this database. */
	private static String jsonTypeHere() {
		return DATABASE_MAJOR_VERSION < 21 ? "Oracle " + DATABASE_MAJOR_VERSION + " has no JSON type" : "JSON type";
	}

	@Test
	@DisplayName("a Map, a List and a PlsqlJson against an XMLTYPE and a RAW version: no version takes the JSON"
			+ " document, said so, not XMLTYPE's refusal")
	void overloads() {
		for (Runnable call : List.<Runnable>of(() -> notXml.overloadMap(Map.of("a", 1)),
				() -> notXml.overloadList(List.of(1)), () -> notXml.overloadJson(PlsqlJson.of("{}")))) {
			assertThatThrownBy(call::run).isInstanceOf(PlsqlMappingException.class)
					.hasMessageContaining("no version of").hasMessageContaining("a JSON document")
					.hasMessageContaining(jsonTypeHere()).hasMessageNotContaining("does not carry yet");
		}
		assertThat(notXml.overloadBytes(new byte[] { 1 })).isEqualTo("RAW");
	}

	@Test
	@DisplayName("a Map against an XMLTYPE alone: refused as a JSON document, not XML; a text, as XMLTYPE")
	void only_xml() {
		assertThatThrownBy(() -> notXml.onlyXmlMap(Map.of("a", 1))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("is Oracle's XMLTYPE, and a Map is a JSON document, not XML")
				.hasMessageContaining(jsonTypeHere());
		assertThatThrownBy(() -> notXml.onlyXmlText("<a/>")).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("does not carry yet").hasMessageNotContaining("JSON document");
	}

	@Test
	@DisplayName("as before: a PlsqlJson to a CLOB, and a List to a TABLE OF, which needs no JSON")
	void unchanged() {
		assertThat(notXml.onlyClobJson(PlsqlJson.of("{\"a\":1}"))).isEqualTo("{\"a\":1}");
		assertThat(notXml.tableList(List.of(1L, 2L))).isEqualTo("TABLE 2");
	}

	@Test
	@DisplayName("DBMS_AQ.ENQUEUE with a Map payload, before 21c: no JSON version, said so")
	void dbms_aq_before_21c() {
		org.junit.jupiter.api.Assumptions.assumeTrue(DATABASE_MAJOR_VERSION < 21, "21c has the JSON version");
		assertThatThrownBy(() -> PlsqlPackages.validate(pkg(AqJson.class))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("PAYLOAD").hasMessageContaining("a JSON document")
				.hasMessageContaining("Oracle " + DATABASE_MAJOR_VERSION + " has no JSON type")
				.hasMessageNotContaining("does not carry yet");
	}
}
