package io.github.rponte.penitent.internal.convert;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * An attribute's temporary LOB and local time zone's bytes, made by its family since #584, were chosen by string tests
 * on the attribute's type name: {@code TemporaryLobs.forLob}'s {@code endsWith("CLOB")} and {@code equals("BLOB")},
 * and {@code OracleTimeZoneCodec.isLocalTimeZone}. Each family's hook still runs the same test, so the families must
 * be exactly the types those tests picked, for every spelling the dictionary gives.
 */
class StructWriteFamiliesTest {

	/** The spellings of ALL_TYPE_ATTRS and ALL_PLSQL_TYPE_ATTRS, with and without a precision, and their neighbors. */
	private static final List<String> SPELLINGS = List.of("CLOB", "NCLOB", "BLOB", "BFILE", "LONG", "LONG RAW",
			"PL/SQL LONG", "PL/SQL LONG RAW", "RAW", "VARCHAR2", "NVARCHAR2", "CHAR", "NCHAR", "NUMBER", "FLOAT",
			"BINARY_DOUBLE", "BINARY_FLOAT", "DATE", "TIMESTAMP", "TIMESTAMP(6)", "TIMESTAMP WITH TIME ZONE",
			"TIMESTAMP(6) WITH TIME ZONE", "TIMESTAMP(3) WITH TIME ZONE", "TIMESTAMP WITH LOCAL TIME ZONE",
			"TIMESTAMP(6) WITH LOCAL TIME ZONE", "TIMESTAMP(9) WITH LOCAL TIME ZONE", "TIMESTAMP WITH TZ",
			"TIMESTAMP WITH LOCAL TZ", "TIMESTAMP(6) WITH LOCAL TZ", "INTERVAL DAY TO SECOND",
			"INTERVAL DAY(2) TO SECOND(6)", "INTERVAL YEAR TO MONTH", "INTERVAL YEAR(2) TO MONTH", "BOOLEAN",
			"PL/SQL BOOLEAN", "ROWID", "UROWID", "JSON", "XMLTYPE", "SYS.XMLTYPE", "PLS_INTEGER", "PL/SQL PLS INTEGER");

	@Test
	@DisplayName("a CLOB's family is every type the LOB's test made a temporary CLOB for, an NCLOB's the national one, and a BLOB's the BLOB")
	void lobs() {
		for (String spelling : SPELLINGS) {
			OracleType type = OracleType.of(OracleScalar.of(spelling));
			assertThat(type instanceof OracleClob).as(spelling).isEqualTo(spelling.endsWith("CLOB"));
			assertThat(type instanceof OracleBlob).as(spelling).isEqualTo(spelling.equals("BLOB"));
		}
	}

	@Test
	@DisplayName("every type the local time zone's test built the bytes of is a time zone's family")
	void local_time_zones() {
		for (String spelling : SPELLINGS) {
			OracleType type = OracleType.of(OracleScalar.of(spelling));
			if (OracleTimeZoneCodec.isLocalTimeZone(spelling)) {
				assertThat(type).as(spelling).isInstanceOf(OracleTimestampTz.class);
			}
		}
	}
}
