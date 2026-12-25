package io.github.rponte.penitent.internal.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * What the paths ask of a type, and only that (#608): how a value is sent and checked as encoded is the family's, so
 * that a path cannot take a step of it apart, in another order.
 */
class OracleTypeShapeTest {

	private static List<String> methods() {
		return Arrays.stream(OracleType.class.getDeclaredMethods()).filter(m -> !Modifier.isStatic(m.getModifiers()))
				.map(Method::getName).sorted().toList();
	}

	@Test
	@DisplayName("the type's rules, a parameter's, a stub's, an attribute's and an element's write, and a read: 14")
	void what_the_paths_ask() {
		assertThat(methods()).containsExactly("bind", "bindable", "declared", "read", "read", "received", "refusal",
				"sentAsLobSqlType", "shown", "sqlType", "timeZoneRefusal", "toStructOrArray", "toStructOrArray",
				"writable");
	}

	@Test
	@DisplayName("sending and checking as encoded are the family's steps, not the interface's")
	void steps_are_the_familys() {
		assertThat(methods()).doesNotContain("sent", "encoded", "forArray", "sentAsLob");
	}
}
