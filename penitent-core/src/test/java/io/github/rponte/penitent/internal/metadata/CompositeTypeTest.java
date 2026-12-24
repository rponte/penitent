package io.github.rponte.penitent.internal.metadata;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.internal.metadata.CompositeType.Kind;

/** The name the driver addresses each form by: {@code DriverAddressingTest} shows why. */
class CompositeTypeTest {

	@Test
	@DisplayName("an OBJECT and a package RECORD: the owner, a dot and the name")
	void object_and_record() {
		assertThat(new CompositeType(Kind.OBJECT, "PENITENT_IT_CORE", null, "ADDRESS_T", "ADDRESS_T").qualifiedBindName())
				.isEqualTo("PENITENT_IT_CORE.ADDRESS_T");
		assertThat(new CompositeType(Kind.PLSQL_RECORD, "PENITENT_IT_CORE", "PKG", "REC", "PKG.REC").qualifiedBindName())
				.isEqualTo("PENITENT_IT_CORE.PKG.REC");
	}

	@Test
	@DisplayName("a %ROWTYPE: the owner in quotes, which is what driver 21 needs to keep the suffix")
	void rowtype() {
		assertThat(new CompositeType(Kind.ROWTYPE, "PENITENT_IT_CORE", null, "FIXTURE_ITEM", "FIXTURE_ITEM%ROWTYPE")
				.qualifiedBindName()).isEqualTo("\"PENITENT_IT_CORE\".FIXTURE_ITEM%ROWTYPE");
	}

	@Test
	@DisplayName("a name with a part that needs quotes: every part in quotes, the only spelling every driver resolves")
	void name_that_needs_quotes() {
		assertThat(new CompositeType(Kind.OBJECT, "PENITENT_IT_CORE", null, "Two Words_T", "Two Words_T").qualifiedBindName())
				.isEqualTo("\"PENITENT_IT_CORE\".\"Two Words_T\"");
		assertThat(new CompositeType(Kind.PLSQL_RECORD, "PENITENT_IT_CORE", "PKG", "Mixed_Rec", "PKG.Mixed_Rec")
				.qualifiedBindName()).isEqualTo("\"PENITENT_IT_CORE\".\"PKG\".\"Mixed_Rec\"");
		assertThat(new CompositeType(Kind.PLSQL_RECORD, "PENITENT_IT_CORE", "Mixed_Pkg", "ITEM_REC", "Mixed_Pkg.ITEM_REC")
				.qualifiedBindName()).isEqualTo("\"PENITENT_IT_CORE\".\"Mixed_Pkg\".\"ITEM_REC\"");
		assertThat(new CompositeType(Kind.ROWTYPE, "PENITENT_IT_CORE", null, "Two Words", "Two Words%ROWTYPE")
				.qualifiedBindName()).isEqualTo("\"PENITENT_IT_CORE\".\"Two Words\"%ROWTYPE");
	}

	@Test
	@DisplayName("a collection's name follows the same rule")
	void collection_name() {
		assertThat(CompositeType.qualified("PENITENT_IT_CORE", "PKG", "ITEM_LIST")).isEqualTo("PENITENT_IT_CORE.PKG.ITEM_LIST");
		assertThat(CompositeType.qualified("PENITENT_IT_CORE", null, "Two Words_List"))
				.isEqualTo("\"PENITENT_IT_CORE\".\"Two Words_List\"");
	}

	@Test
	@DisplayName("a part goes plain only if SQL reads it the same without quotes: upper case, a letter first, then letters, digits, _, $ and #")
	void ordinary_identifiers() {
		assertThat(CompositeType.qualified("S", null, "A1_$#")).isEqualTo("S.A1_$#");
		assertThat(CompositeType.qualified("S", null, "Z")).isEqualTo("S.Z");
		for (String needsQuotes : new String[] { "a", "Ab", "1A", "_A", "$A", "A-B", "A B", "Ç", "AÇ", "A.B", "" }) {
			assertThat(CompositeType.qualified("S", null, needsQuotes)).as(needsQuotes)
					.isEqualTo("\"S\".\"" + needsQuotes + "\"");
		}
	}
}
