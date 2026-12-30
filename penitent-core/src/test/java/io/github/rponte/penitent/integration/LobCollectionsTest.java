package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlType;

/**
 * A collection of {@code CLOB}, {@code NCLOB} or {@code BLOB} is sent, each element as an attribute of its type is
 * (#509): each element failed in the driver, {@code ORA-17059}, whatever its value, as an {@code IN}, an {@code IN OUT},
 * an attribute, a field and a block's bind. The routines give back what they got.
 */
class LobCollectionsTest extends OracleIntegrationTest {

	/**
	 * Above the 32 KB a PL/SQL text holds, in characters of two bytes in AL32UTF8, which WE8DEC holds too: a CLOB is in
	 * the database's character set, and one it has not is refused before the call (#460).
	 */
	static final String LONG_TEXT = "çãé".repeat(12_000);

	/** Above 32 KB, with a character beyond the BMP, which an NCLOB holds in the national character set. */
	static final String LONG_NATIONAL = "çã€😀".repeat(10_000);

	static final byte[] LONG_BYTES = bytes(40_000);

	record LobObj(List<String> notes, List<byte[]> files) {
	}

	@PlsqlPackage("FIXTURE_LOB_COLLECTIONS")
	interface Lobs {
		List<String> echoClobs(List<String> p);

		List<String> echoNclobs(List<String> p);

		List<byte[]> echoBlobs(List<byte[]> p);

		List<String> echoArray(List<String> p);

		void inoutClobs(PlsqlOut<List<String>> p);

		LobObj echoObj(LobObj p);

		LobObj echoRec(LobObj p);

		List<String> echoPkgClobs(List<String> p);

		String lengths(List<String> p);
	}

	interface Blocks {
		@PlsqlBlock(value = "begin :result := FIXTURE_LOB_COLLECTIONS.echo_clobs(:p); end;", resultType = "LOBC_CLOBS")
		List<String> echo(@PlsqlType("LOBC_CLOBS") List<String> p);
	}

	private final Lobs lobs = PlsqlPackages.create(Lobs.class, DATA_SOURCE);

	private static byte[] bytes(int length) {
		byte[] bytes = new byte[length];
		for (int i = 0; i < length; i++) {
			bytes[i] = (byte) i;
		}
		return bytes;
	}

	@Test
	@DisplayName("a TABLE OF CLOB, of NCLOB and of BLOB as an IN, short, empty, NULL and above 32 KB, an NCLOB's with"
			+ " characters beyond the database's character set")
	void parameters() {
		assumePackageTypesBound();
		// an empty text is an empty LOB, apart from NULL, as for a LOB attribute
		List<String> texts = Arrays.asList("42", "", null, LONG_TEXT);
		assertThat(lobs.echoClobs(texts)).isEqualTo(texts);
		List<String> national = Arrays.asList("42", "", null, LONG_NATIONAL);
		assertThat(lobs.echoNclobs(national)).isEqualTo(national);
		assertThat(lobs.echoArray(texts)).isEqualTo(texts);
		assertThat(lobs.echoPkgClobs(texts)).isEqualTo(texts);
		assertThat(lobs.lengths(List.of("42", LONG_TEXT))).isEqualTo("2;" + LONG_TEXT.length() + ";");

		List<byte[]> files = lobs.echoBlobs(Arrays.asList(new byte[] { 1, 2, 3 }, null, LONG_BYTES));
		assertThat(files).hasSize(3);
		assertThat(files.get(0)).containsExactly(1, 2, 3);
		assertThat(files.get(1)).isNull();
		assertThat(files.get(2)).isEqualTo(LONG_BYTES);
	}

	@Test
	@DisplayName("a TABLE OF CLOB as an IN OUT")
	void in_out() {
		PlsqlOut<List<String>> notes = PlsqlOut.of(List.of("42", LONG_TEXT));
		lobs.inoutClobs(notes);
		assertThat(notes.get()).containsExactly("42", LONG_TEXT, "added");
	}

	@Test
	@DisplayName("an OBJECT's and a RECORD's attribute of TABLE OF CLOB and of BLOB")
	void attributes_and_fields() {
		assumePackageTypesBound();
		LobObj value = new LobObj(List.of("42", LONG_TEXT), List.of(LONG_BYTES));
		for (LobObj back : List.of(lobs.echoObj(value), lobs.echoRec(value))) {
			assertThat(back.notes()).containsExactly("42", LONG_TEXT);
			assertThat(back.files()).hasSize(1);
			assertThat(back.files().get(0)).isEqualTo(LONG_BYTES);
		}
	}

	@Test
	@DisplayName("a block's bind of TABLE OF CLOB, named with @PlsqlType")
	void block() {
		Blocks blocks = PlsqlPackages.create(Blocks.class, DATA_SOURCE);
		assertThat(blocks.echo(List.of("42", LONG_TEXT))).containsExactly("42", LONG_TEXT);
	}
}
