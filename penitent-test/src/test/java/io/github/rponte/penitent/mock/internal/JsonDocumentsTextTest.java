package io.github.rponte.penitent.mock.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The PL/SQL that tells two JSON documents apart, without a database: from 18c on the same as before #381, byte for
 * byte, as {@code same-document-18c.sql} keeps it; before 18c, strings by their UTF-8 bytes.
 */
class JsonDocumentsTextTest {

	@Test
	@DisplayName("from 18c on, the PL/SQL is the same as before #381, byte for byte")
	void the_same_from_18c_on() throws IOException {
		try (InputStream before = JsonDocumentsTextTest.class.getResourceAsStream("same-document-18c.sql")) {
			assertThat(JsonDocuments.sameDocument(false))
					.isEqualTo(new String(before.readAllBytes(), StandardCharsets.UTF_8));
		}
	}

	@Test
	@DisplayName("before 18c, a string by its UTF-8 bytes, never by get_Clob")
	void by_the_bytes_before_18c() {
		assertThat(JsonDocuments.sameDocument(true))
				.contains("l_penitent_same_bytes(p_a.get_Blob(p_key), p_b.get_Blob(p_key))",
						"l_penitent_item_bytes(p_a, p_b, p_index)")
				.doesNotContain("get_Clob");
	}
}
