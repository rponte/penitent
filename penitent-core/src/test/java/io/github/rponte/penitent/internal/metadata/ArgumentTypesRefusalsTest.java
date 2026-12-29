package io.github.rponte.penitent.internal.metadata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.internal.metadata.Dictionary.Attribute;
import io.github.rponte.penitent.internal.metadata.Dictionary.CollectionOf;
import io.github.rponte.penitent.internal.metadata.Dictionary.Element;

/**
 * What Oracle 11.2's dictionary does not give of a package's types, read from its routines' arguments, refused
 * naming the type and the way out (#451): an {@code INDEX BY}'s key, and the table of a {@code %ROWTYPE} that no table
 * the package depends on has the columns of.
 */
class ArgumentTypesRefusalsTest {

	private static final Element NUMBER = new Element(null, null, "NUMBER", null);

	@Test
	@DisplayName("an INDEX BY is refused, its key unknown; a nested table and a VARRAY go")
	void index_by() {
		assertThat(Dictionary.requireKeysKnown(Map.of("NAMES", new CollectionOf(NUMBER, null)), "APP", "PKG"))
				.containsKey("NAMES");
		assertThatThrownBy(() -> Dictionary.requireKeysKnown(
				Map.of("BY_ID", new CollectionOf(NUMBER, Dictionary.UNKNOWN_KEY)), "APP", "PKG"))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessage("APP.PKG.BY_ID is an INDEX BY, and Oracle 11.2's dictionary does not say its key's type,"
						+ " PLS_INTEGER or VARCHAR2, which reading or sending it needs: declare a nested table, TABLE OF,"
						+ " or use Oracle 12c or later");
	}

	@Test
	@DisplayName("a field or an element of a %ROWTYPE no table names is refused; one a table names goes")
	void unnamed_rowtype() {
		Attribute named = new Attribute(1, "ITEM", "ITEMS%ROWTYPE", "APP", null, null, null, null);
		Attribute unnamed = new Attribute(2, "CUR", null, null, null, null, null, null);
		assertThat(Dictionary.requireRowtypesNamed(Map.of("HOLDER", List.of(named)), "APP", "PKG"))
				.containsKey("HOLDER");
		assertThatThrownBy(() -> Dictionary.requireRowtypesNamed(Map.of("HOLDER", List.of(named, unnamed)), "APP",
				"PKG")).isInstanceOf(PlsqlMappingException.class)
				.hasMessageStartingWith("CUR of APP.PKG.HOLDER is a %ROWTYPE whose table or cursor Oracle 11.2's"
						+ " dictionary does not name");
		assertThatThrownBy(() -> Dictionary.requireKeysKnown(
				Map.of("ROWS", new CollectionOf(new Element(null, null, null, null), null)), "APP", "PKG"))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageStartingWith("APP.PKG.ROWS is a collection of a %ROWTYPE whose table or cursor");
	}
}
