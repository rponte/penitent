package io.github.rponte.penitent.mock.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** What {@code verify} leaves out of a recorded composite, at the text the mocks' writers wrote (#322, #707). */
class JsonStripTest {

	@Test
	@DisplayName("a member left out; the others copied as written, a number beyond NUMBER and escapes included")
	void member() {
		assertThat(JsonStrip.stripped("{\"ID\":1E+300,\"AT\":\"2026-12-30T08:09:10\",\"NOTE\":\"a\\\"},[b\"}",
				List.of(List.of("AT")))).isEqualTo("{\"ID\":1E+300,\"NOTE\":\"a\\\"},[b\"}");
	}

	@Test
	@DisplayName("the first and the last member, and every member, which leaves {}")
	void edges() {
		String json = "{\"A\":1,\"B\":2,\"C\":3}";
		assertThat(JsonStrip.stripped(json, List.of(List.of("A")))).isEqualTo("{\"B\":2,\"C\":3}");
		assertThat(JsonStrip.stripped(json, List.of(List.of("C")))).isEqualTo("{\"A\":1,\"B\":2}");
		assertThat(JsonStrip.stripped(json, List.of(List.of("A"), List.of("B"), List.of("C")))).isEqualTo("{}");
	}

	@Test
	@DisplayName("nested: within a member, within each element of an array, and within each value of an INDEX BY")
	void nested() {
		assertThat(JsonStrip.stripped("{\"LEG\":{\"FROM\":\"SP\",\"AT\":1},\"ITEMS\":[{\"ID\":1,\"AT\":2},null,{\"AT\":3}]}",
				List.of(List.of("LEG", "AT"), List.of("ITEMS", "*", "AT"))))
				.isEqualTo("{\"LEG\":{\"FROM\":\"SP\"},\"ITEMS\":[{\"ID\":1},null,{}]}");
		assertThat(JsonStrip.stripped("{\"-5\":{\"ID\":1,\"AT\":2},\"7\":{\"ID\":3,\"AT\":4}}",
				List.of(List.of("*", "AT")))).isEqualTo("{\"-5\":{\"ID\":1},\"7\":{\"ID\":3}}");
	}

	@Test
	@DisplayName("a path through a null or a missing member removes nothing; no path, the text itself")
	void nothing() {
		String json = "{\"LEG\":null,\"ITEMS\":[]}";
		assertThat(JsonStrip.stripped(json, List.of(List.of("LEG", "AT"), List.of("MISSING"),
				List.of("ITEMS", "*", "AT")))).isEqualTo(json);
		assertThat(JsonStrip.stripped(json, List.of())).isSameAs(json);
	}
}
