package io.github.rponte.penitent.internal.metadata;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.internal.metadata.Dictionary.ArgumentNode;
import io.github.rponte.penitent.internal.metadata.Dictionary.ArgumentRow;

/**
 * A routine's {@code ALL_ARGUMENTS} rows linked as their trees, before 18c, where a composite argument lists its fields
 * and its element as the rows one level down that follow it, in a preorder walk (#451).
 */
class ArgumentTreeTest {

	private static ArgumentRow row(int sequence, int level, String name, String dataType) {
		return new ArgumentRow(sequence, level, new ArgumentNode(name, dataType, null, null, null, null, null, null,
				null, null, null, new ArrayList<>()));
	}

	private static List<String> names(ArgumentNode node) {
		return node.children().stream().map(ArgumentNode::name).toList();
	}

	@Test
	@DisplayName("a RECORD's fields, a nested RECORD's and a collection's element hang from the row one level up")
	void nested() {
		// f(p_a rec_t, p_b list_t) RETURN NUMBER, rec_t (id NUMBER, inner inner_t (x VARCHAR2, y DATE)),
		// list_t TABLE OF rec2_t (z NUMBER)
		Map<Integer, ArgumentNode> nodes = Dictionary.treeOf(List.of(
				row(1, 0, null, "NUMBER"),
				row(2, 0, "P_A", "PL/SQL RECORD"),
				row(3, 1, "ID", "NUMBER"),
				row(4, 1, "INNER", "PL/SQL RECORD"),
				row(5, 2, "X", "VARCHAR2"),
				row(6, 2, "Y", "DATE"),
				row(7, 0, "P_B", "TABLE"),
				row(8, 1, null, "PL/SQL RECORD"),
				row(9, 2, "Z", "NUMBER")));

		assertThat(names(nodes.get(1))).isEmpty();
		assertThat(names(nodes.get(2))).containsExactly("ID", "INNER");
		assertThat(names(nodes.get(4))).containsExactly("X", "Y");
		assertThat(nodes.get(7).children()).singleElement().extracting(ArgumentNode::dataType)
				.isEqualTo("PL/SQL RECORD");
		assertThat(names(nodes.get(8))).containsExactly("Z");
		assertThat(nodes).hasSize(9);
	}

	@Test
	@DisplayName("a row of level 0 starts another argument: nothing of the one before hangs from it")
	void arguments_apart() {
		Map<Integer, ArgumentNode> nodes = Dictionary.treeOf(List.of(
				row(1, 0, "P_A", "PL/SQL RECORD"),
				row(2, 1, "A1", "NUMBER"),
				row(3, 0, "P_B", "PL/SQL RECORD"),
				row(4, 1, "B1", "NUMBER"),
				row(5, 1, "B2", "NUMBER")));

		assertThat(names(nodes.get(1))).containsExactly("A1");
		assertThat(names(nodes.get(3))).containsExactly("B1", "B2");
	}
}
