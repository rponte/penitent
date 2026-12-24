package io.github.rponte.penitent.internal.proxy;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.internal.convert.OracleBinaryFloat;
import io.github.rponte.penitent.internal.convert.OracleBoolean;
import io.github.rponte.penitent.internal.convert.OracleRaw;
import io.github.rponte.penitent.internal.convert.OracleText;
import io.github.rponte.penitent.internal.convert.OracleTimestampTz;
import io.github.rponte.penitent.internal.convert.OracleType;
import io.github.rponte.penitent.internal.convert.OracleScalar;
import io.github.rponte.penitent.internal.metadata.RoutineMetadata.Argument;

/**
 * A parameter's bind and its registration as a LOB were chosen by string tests on its {@code DATA_TYPE}: a
 * {@code BOOLEAN}'s code, {@code BINARY_DOUBLE}'s and {@code BINARY_FLOAT}'s setters, {@code NVARCHAR2}'s and
 * {@code NCHAR}'s {@code setNString}, an {@code IN OUT}'s local time zone (#510), and an {@code IN OUT} of text or bytes
 * at 32,767 bytes registered as a LOB. Part 3a of step 3 has each family make them (#588), each running the same test
 * on its own type, so every spelling the test picked must resolve to that family.
 */
class ParameterWireFamiliesTest {

	private static Argument argument(String dataType) {
		return new Argument(1, "P", dataType, "IN", null, null, null, false);
	}

	private static List<String> spellings() {
		List<String> all = new ArrayList<>(SqlTypeOfTest.DICTIONARY_TYPES);
		all.addAll(List.of("PLS_INTEGER", "INTEGER", "SMALLINT", "DECIMAL", "SIMPLE_INTEGER", "VARCHAR",
				"PL/SQL PLS INTEGER", "PL/SQL BINARY INTEGER", "PL/SQL LONG", "PL/SQL LONG RAW"));
		return all;
	}

	private static OracleType typeOf(String dataType) {
		return OracleType.of(RoutineCall.scalarOf(argument(dataType)));
	}

	@Test
	@DisplayName("every spelling a bind's string test picked resolves to the family that now binds it")
	void each_test_picks_its_family() {
		for (String type : spellings()) {
			OracleType resolved = typeOf(type);
			if (OracleScalar.isBoolean(type)) {
				assertThat(resolved).as(type).isInstanceOf(OracleBoolean.class);
			}
			if (type.equals("BINARY_DOUBLE") || type.equals("BINARY_FLOAT")) {
				assertThat(resolved).as(type).isInstanceOf(OracleBinaryFloat.class);
			}
			if (type.equals("NVARCHAR2") || type.equals("NCHAR")) {
				assertThat(resolved).as(type).isInstanceOf(OracleText.class);
			}
			if (type.equals("TIMESTAMP WITH LOCAL TIME ZONE")) {
				assertThat(resolved).as(type).isInstanceOf(OracleTimestampTz.class);
			}
		}
	}

	@Test
	@DisplayName("every spelling an IN OUT is sent as a LOB of resolves to the text's or the bytes' family, as its LOB's register picked")
	void sent_as_lob() {
		for (String type : spellings()) {
			OracleType resolved = typeOf(type);
			if (type.equals("RAW") || type.equals("LONG RAW")) {
				assertThat(resolved).as(type).isInstanceOf(OracleRaw.class);
				assertThat(type.endsWith("RAW")).as(type).isTrue();
			}
			if (type.equals("VARCHAR2") || type.equals("VARCHAR") || type.equals("CHAR") || type.equals("LONG")) {
				assertThat(resolved).as(type).isInstanceOf(OracleText.class);
				assertThat(type.endsWith("RAW")).as(type).isFalse();
			}
		}
	}
}
