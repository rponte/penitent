package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.ThrowingSupplier;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlIgnoreAttributes;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlType;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * Oracle's {@code XMLTYPE}, which Penitent does not carry yet (#122), refused clearly in every place (#386). Before,
 * a scalar failed in the database with {@code PLS-00306} or {@code PLS-00382}, after {@code validate} passed; a
 * composite's attribute or a collection's element was refused as a type that does not exist; and a cursor's column
 * failed with {@code NoClassDefFoundError}, a JVM {@code Error}, or, with Oracle's XML jars, came back as the
 * {@code toString()} of an {@code oracle.xdb.XMLType}, without a word.
 */
class XmlTypeRefusalTest extends OracleIntegrationTest {

	@PlsqlType("FIXTURE_XML_HOLDER_T")
	public record Holder(BigDecimal id, String doc) {
	}

	public record Rec(BigDecimal id, String doc) {
	}

	/** The holder without its document, which the class leaves out, and sends as NULL. */
	@PlsqlType("FIXTURE_XML_HOLDER_T")
	@PlsqlIgnoreAttributes(value = "DOC", writesNull = true)
	public record HolderId(BigDecimal id) {
	}

	public record Row(BigDecimal id, String doc) {
	}

	@PlsqlPackage("FIXTURE_XMLTYPE")
	interface Scalars {
		String textOf(String pDoc);

		String doc();

		void outDoc(PlsqlOut<String> pDoc);

		void inOutDoc(PlsqlOut<String> pDoc);
	}

	@PlsqlPackage("FIXTURE_XMLTYPE")
	interface Composites {
		Holder holder();

		BigDecimal idOf(Holder pHolder);

		Rec recOf();

		List<String> listOf();

		List<String> indexByOf();
	}

	@PlsqlPackage("FIXTURE_XMLTYPE")
	interface Cursors {
		List<Row> docs();

		List<Row> typedDocs();
	}

	interface Blocks {
		@PlsqlBlock("begin open :result for select 1 as id, xmltype('<a>1</a>') as doc from dual; end;")
		List<Row> rows();
	}

	@PlsqlPackage("FIXTURE_XMLTYPE")
	interface WaysOut {
		String docText();

		List<Row> docTexts();
	}

	@PlsqlPackage("FIXTURE_XMLTYPE")
	interface IgnoringSent {
		BigDecimal idOf(HolderId pHolder);
	}

	@PlsqlPackage("FIXTURE_XMLTYPE")
	interface IgnoringRead {
		HolderId holder();
	}

	interface BlockWaysOut {
		// snippet: types/xmltype-block
		@PlsqlBlock("begin :result := fixture_xmltype.text_of(XMLTYPE(:doc)); end;")
		String textOf(String doc);

		@PlsqlBlock("begin :result := fixture_xmltype.doc().getClobVal(); end;")
		String doc();
		// end-snippet
	}

	private static PlsqlMappingException refusal(ThrowingSupplier<?> call) {
		Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(() -> call.get());
		assertThat(thrown).isInstanceOf(PlsqlMappingException.class);
		return (PlsqlMappingException) thrown;
	}

	@Nested
	@DisplayName("A routine's parameter or return value: refused before the call, not PLS-00306 from the database")
	class Scalar {

		final Scalars scalars = PlsqlPackages.create(Scalars.class, DATA_SOURCE);

		@Test
		@DisplayName("an IN parameter")
		void in() {
			assertThat(refusal(() -> scalars.textOf("<a>1</a>")))
					.hasMessageContaining("P_DOC")
					.hasMessageContaining("XMLTYPE, which Penitent does not carry")
					.hasMessageContaining("XMLTYPE(:")
					.hasMessageNotContaining("PLS-");
		}

		@Test
		@DisplayName("a return value")
		void returned() {
			assertThat(refusal(scalars::doc))
					.hasMessageContaining("return value")
					.hasMessageContaining("XMLTYPE, which Penitent does not carry")
					.hasMessageContaining("getClobVal()");
		}

		@Test
		@DisplayName("an OUT and an IN OUT, whose PlsqlOut keeps its value")
		void out() {
			PlsqlOut<String> out = PlsqlOut.of("kept");
			assertThat(refusal(() -> {
				scalars.outDoc(out);
				return null;
			})).hasMessageContaining("P_DOC").hasMessageContaining("XMLTYPE, which Penitent does not carry");
			assertThat(out.get()).isEqualTo("kept");
			assertThat(refusal(() -> {
				scalars.inOutDoc(out);
				return null;
			})).hasMessageContaining("P_DOC").hasMessageContaining("XMLTYPE, which Penitent does not carry");
		}

		@Test
		@DisplayName("validate refuses each method, where it passed")
		void validated() {
			assertThatThrownBy(() -> PlsqlPackages.validate(scalars))
					.isInstanceOf(PlsqlMappingException.class)
					.hasMessageContaining("4 methods")
					.hasMessageContaining("textOf")
					.hasMessageContaining("doc()")
					.hasMessageContaining("outDoc")
					.hasMessageContaining("inOutDoc");
		}
	}

	@Nested
	@DisplayName("An attribute, a field or a collection's element: refused naming it, not as a type that is not there")
	class Composite {

		final Composites composites = PlsqlPackages.create(Composites.class, DATA_SOURCE);

		@Test
		@DisplayName("an OBJECT's attribute, read and sent")
		void attribute() {
			assertThat(refusal(composites::holder))
					.hasMessageContaining("attribute DOC of FIXTURE_XML_HOLDER_T")
					.hasMessageContaining("XMLTYPE, which Penitent does not carry")
					.hasMessageNotContaining("does not exist");
			assertThat(refusal(() -> composites.idOf(new Holder(BigDecimal.ONE, "<a>1</a>"))))
					.hasMessageContaining("attribute DOC of FIXTURE_XML_HOLDER_T")
					.hasMessageContaining("XMLTYPE, which Penitent does not carry");
		}

		@Test
		@DisplayName("a RECORD's field")
		void field() {
			assertThat(refusal(composites::recOf))
					.hasMessageContaining("attribute DOC of")
					.hasMessageContaining("REC_T")
					.hasMessageContaining("XMLTYPE, which Penitent does not carry")
					.hasMessageNotContaining("does not exist");
		}

		@Test
		@DisplayName("a TABLE OF XMLTYPE and an INDEX BY of XMLTYPE")
		void element() {
			assertThat(refusal(composites::listOf))
					.hasMessageContaining("collection FIXTURE_XML_LIST_T holds XMLTYPE, which Penitent does not carry")
					.hasMessageNotContaining("does not exist");
			assertThat(refusal(composites::indexByOf))
					.hasMessageContaining("collection FIXTURE_XMLTYPE.INDEX_BY_T holds XMLTYPE, which Penitent does not"
							+ " carry");
		}

		@Test
		@DisplayName("validate refuses each method")
		void validated() {
			assertThatThrownBy(() -> PlsqlPackages.validate(composites))
					.isInstanceOf(PlsqlMappingException.class)
					.hasMessageContaining("5 methods")
					.hasMessageNotContaining("does not exist");
		}
	}

	@Nested
	@DisplayName("A cursor's column: refused before any row is read, not a NoClassDefFoundError")
	class CursorColumn {

		@Test
		@DisplayName("of a weak cursor")
		void weak() {
			Cursors cursors = PlsqlPackages.create(Cursors.class, DATA_SOURCE);
			assertThat(refusal(cursors::docs))
					.hasMessageContaining("column DOC")
					.hasMessageContaining("XMLTYPE, which Penitent does not carry")
					.hasMessageContaining("XMLSERIALIZE(DOCUMENT");
		}

		@Test
		@DisplayName("of a strong cursor")
		void strong() {
			Cursors cursors = PlsqlPackages.create(Cursors.class, DATA_SOURCE);
			assertThat(refusal(cursors::typedDocs))
					.hasMessageContaining("column DOC")
					.hasMessageContaining("XMLTYPE, which Penitent does not carry");
		}

		@Test
		@DisplayName("of a block's :result")
		void block() {
			Blocks blocks = PlsqlPackages.create(Blocks.class, DATA_SOURCE);
			assertThat(refusal(blocks::rows))
					.hasMessageContaining("column DOC")
					.hasMessageContaining("XMLTYPE, which Penitent does not carry");
		}
	}

	@Nested
	@DisplayName("An ignored attribute read, without Oracle's XML jars: refused, not ORA-17001 from the driver")
	class IgnoredRead {

		@Test
		@DisplayName("by validate and before the first call, as the driver reads every attribute, the ignored ones too")
		void refused() {
			IgnoringRead ignoring = PlsqlPackages.create(IgnoringRead.class, DATA_SOURCE);
			assertThatThrownBy(() -> PlsqlPackages.validate(ignoring))
					.isInstanceOf(PlsqlMappingException.class)
					.hasMessageContaining("HolderId ignores DOC of FIXTURE_XML_HOLDER_T, an XMLTYPE")
					.hasMessageContaining("can be sent, but not read");
			assertThat(refusal(ignoring::holder))
					.hasMessageContaining("can be sent, but not read")
					.hasMessageNotContaining("ORA-17001:");
		}
	}

	@Nested
	@DisplayName("The ways out the refusal names, which work")
	class WayOut {

		@Test
		@DisplayName("the text as a CLOB, returned and as a cursor's column")
		void text() {
			WaysOut ways = PlsqlPackages.create(WaysOut.class, DATA_SOURCE);
			assertThat(ways.docText()).isEqualTo("<a>1</a>");
			assertThat(ways.docTexts()).containsExactly(new Row(BigDecimal.ONE, "<a>1</a>"));
		}

		@Test
		@DisplayName("an attribute the class leaves out with @PlsqlIgnoreAttributes, sent NULL")
		void ignored_sent() {
			IgnoringSent ignoring = PlsqlPackages.create(IgnoringSent.class, DATA_SOURCE);
			PlsqlPackages.validate(ignoring);
			assertThat(ignoring.idOf(new HolderId(BigDecimal.TEN))).isEqualByComparingTo("10");
		}

		@Test
		@DisplayName("a block that converts, with XMLTYPE(:doc) and getClobVal()")
		void block() {
			BlockWaysOut ways = PlsqlPackages.create(BlockWaysOut.class, DATA_SOURCE);
			assertThat(ways.textOf("<a>1</a>")).isEqualTo("<a>1</a>");
			assertThat(ways.doc()).isEqualTo("<a>1</a>");
		}
	}
}
