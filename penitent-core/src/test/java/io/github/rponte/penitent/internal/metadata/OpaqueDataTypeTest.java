package io.github.rponte.penitent.internal.metadata;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * An opaque type's {@code DATA_TYPE} in {@code ALL_ARGUMENTS} (#734): {@code OPAQUE/XMLTYPE} on 11.2.0.4 and later,
 * for {@code XMLTYPE}, {@code ANYDATA} and Oracle's other opaque types alike; {@code UNDEFINED} on 11.2.0.2 XE, with the
 * same owner and name, for every one of them. An {@code UNDEFINED} without a type is in both, and is another thing.
 */
class OpaqueDataTypeTest {

	@Test
	@DisplayName("XE's UNDEFINED of a named type is what the others call OPAQUE/XMLTYPE")
	void undefined_of_a_type() {
		assertThat(Dictionary.argumentDataType("UNDEFINED", "XMLTYPE")).isEqualTo("OPAQUE/XMLTYPE");
		assertThat(Dictionary.argumentDataType("UNDEFINED", "ANYDATA")).isEqualTo("OPAQUE/XMLTYPE");
		// DBMS_AQ.ENQUEUE's opaque PAYLOAD, as SYS.STANDARD's <OPAQUE_1>
		assertThat(Dictionary.argumentDataType("UNDEFINED", "STANDARD")).isEqualTo("OPAQUE/XMLTYPE");
	}

	@Test
	@DisplayName("an UNDEFINED without a type, and every other type, as the dictionary gives them")
	void others_kept() {
		assertThat(Dictionary.argumentDataType("UNDEFINED", null)).isEqualTo("UNDEFINED");
		assertThat(Dictionary.argumentDataType("OPAQUE/XMLTYPE", "XMLTYPE")).isEqualTo("OPAQUE/XMLTYPE");
		assertThat(Dictionary.argumentDataType("OBJECT", "POINT_T")).isEqualTo("OBJECT");
		assertThat(Dictionary.argumentDataType("NUMBER", null)).isEqualTo("NUMBER");
		assertThat(Dictionary.argumentDataType(null, null)).isNull();
	}
}
