package io.github.rponte.penitent;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** {@link PlsqlOut}'s helpers for an {@code OUT} that holds {@code null} for SQL {@code NULL} (#221). */
class PlsqlOutTest {

	@Test
	@DisplayName("isPresent: false without a value, true with one, an empty list included")
	void is_present() {
		assertThat(new PlsqlOut<String>().isPresent()).isFalse();
		assertThat(PlsqlOut.of((String) null).isPresent()).isFalse();
		assertThat(PlsqlOut.of("a").isPresent()).isTrue();
		assertThat(PlsqlOut.of(List.of()).isPresent()).isTrue();
	}

	@Test
	@DisplayName("orElse: the value, or the other when there is none")
	void or_else() {
		assertThat(new PlsqlOut<String>().orElse("other")).isEqualTo("other");
		assertThat(PlsqlOut.of("a").orElse("other")).isEqualTo("a");
		assertThat(new PlsqlOut<List<String>>().orElse(List.of())).isEmpty();
		assertThat(PlsqlOut.of(List.of("a")).orElse(List.of())).containsExactly("a");
		assertThat(new PlsqlOut<String>().orElse(null)).isNull();
	}

	@Test
	@DisplayName("orElseGet: the supplier called only when there is no value")
	void or_else_get() {
		AtomicInteger calls = new AtomicInteger();
		assertThat(PlsqlOut.of("a").orElseGet(() -> {
			calls.incrementAndGet();
			return "other";
		})).isEqualTo("a");
		assertThat(calls).hasValue(0);
		assertThat(new PlsqlOut<String>().orElseGet(() -> {
			calls.incrementAndGet();
			return "other";
		})).isEqualTo("other");
		assertThat(calls).hasValue(1);
	}

	@Test
	@DisplayName("toOptional: empty without a value, holding it otherwise, an empty list included")
	void to_optional() {
		assertThat(new PlsqlOut<String>().toOptional()).isEmpty();
		assertThat(PlsqlOut.of("a").toOptional()).contains("a");
		assertThat(PlsqlOut.of(List.<String>of()).toOptional()).contains(List.of());
		assertThat(PlsqlOut.of(List.of("a", "b")).toOptional().map(List::size).orElse(0)).isEqualTo(2);
	}
}
