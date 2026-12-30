package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * An {@code INDEX BY PLS_INTEGER} of LOBs (#643): sent with its keys on every version; read, with its keys and as a
 * list, from 18c on. Oracle 12.2 frees a LOB the {@code INDEX BY} holds as it hands it back, before any driver reads
 * it, {@code ORA-22922}: said with why and the way out, as a RECORD's is (#529).
 */
class IndexByLobsTest extends OracleIntegrationTest {

	record Doc(String v) {
	}

	@PlsqlPackage("FIXTURE_INDEX_BY_LOBS")
	interface Lobs {
		Map<Integer, String> textsOf();

		@PlsqlRoutine("TEXTS_OF")
		List<String> textList();

		Map<Integer, byte[]> bytesOf();

		@PlsqlRoutine("NATIONAL_TEXTS_OF")
		List<String> nationalTexts();

		List<Doc> docsOf();

		void textsOut(PlsqlOut<Map<Integer, String>> value);

		String seenTexts(Map<Integer, String> value);

		String seenBytes(Map<Integer, byte[]> value);
	}

	private final Lobs lobs = pkg(Lobs.class);

	private static final String LONG = "x".repeat(32000) + "y".repeat(8000);

	private static Map<Integer, String> texts() {
		Map<Integer, String> texts = new LinkedHashMap<>();
		texts.put(-5, "a");
		texts.put(7, null);
		texts.put(42, LONG);
		return texts;
	}

	@Test
	@DisplayName("sent with its keys, a CLOB beyond 32 KB, a NULL one and a BLOB, on every version")
	void sent() {
		assumePackageTypesBound();
		assertThat(lobs.seenTexts(texts())).isEqualTo("3: -5=1 7=- 42=40000 ");
		assertThat(lobs.seenBytes(Map.of(3, new byte[] { 1, 2, (byte) 255 }))).isEqualTo("1: 3=0102FF ");
	}

	@Test
	@DisplayName("read from 18c on, with its keys and as a list: CLOB, NCLOB, BLOB, an OBJECT's CLOB, an OUT")
	void read() {
		if (DATABASE_MAJOR_VERSION < 18) {
			return;
		}
		assertThat(lobs.textsOf()).containsExactlyEntriesOf(texts());
		assertThat(lobs.textList()).containsExactly("a", null, LONG);
		assertThat(lobs.bytesOf()).hasEntrySatisfying(3, bytes -> assertThat(bytes).containsExactly(1, 2, 255));
		assertThat(lobs.nationalTexts()).containsExactly("n");
		assertThat(lobs.docsOf()).containsExactly(new Doc("d"));
		PlsqlOut<Map<Integer, String>> out = new PlsqlOut<>();
		lobs.textsOut(out);
		assertThat(out.get()).containsExactlyEntriesOf(texts());
	}

	@Test
	@DisplayName("read before 18c, which frees the LOBs first: said with why, with its keys and as a list, an OBJECT's,"
			+ " an OUT")
	void read_before_18c() {
		assumePackageTypesBound();
		if (DATABASE_MAJOR_VERSION >= 18) {
			return;
		}
		String why = "Oracle before 18c frees a LOB an INDEX BY holds";
		assertThatThrownBy(lobs::textsOf).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("the return value of ").hasMessageContaining("ORA-22922").hasMessageContaining(why)
				.hasMessageEndingWith("have the routine hand back a TABLE OF, or the LOB in an OUT of its own");
		assertThatThrownBy(lobs::textList).isInstanceOf(PlsqlMappingException.class).hasMessageContaining(why);
		assertThatThrownBy(lobs::bytesOf).isInstanceOf(PlsqlMappingException.class).hasMessageContaining(why);
		assertThatThrownBy(lobs::docsOf).isInstanceOf(PlsqlMappingException.class).hasMessageContaining(why);
		assertThatThrownBy(() -> lobs.textsOut(new PlsqlOut<>())).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("P_VALUE of ").hasMessageContaining(why);
	}
}
