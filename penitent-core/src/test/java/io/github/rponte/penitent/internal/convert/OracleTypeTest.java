package io.github.rponte.penitent.internal.convert;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The class each description resolves to, by its family (#567), as decision 0002 lists them. */
class OracleTypeTest {

	private static Class<?> of(String type) {
		return OracleType.of(OracleScalar.of(type)).getClass();
	}

	@Test
	@DisplayName("a class per family, not per name: the integers a number, TIMESTAMP and its time zones apart")
	void by_family() {
		assertThat(of("NUMBER")).isEqualTo(OracleNumber.class);
		assertThat(of("FLOAT")).isEqualTo(OracleNumber.class);
		assertThat(OracleType.of(new OracleScalar("BINARY_INTEGER", "PLS_INTEGER", null, null)))
				.isInstanceOf(OracleNumber.class);
		assertThat(OracleType.of(new OracleScalar("NUMBER", null, 10, 0))).isInstanceOf(OracleNumber.class);
		assertThat(of("INTEGER")).isEqualTo(OracleNumber.class);
		assertThat(of("BINARY_DOUBLE")).isEqualTo(OracleBinaryFloat.class);
		assertThat(of("BINARY_FLOAT")).isEqualTo(OracleBinaryFloat.class);
		assertThat(of("VARCHAR2")).isEqualTo(OracleText.class);
		assertThat(of("NCHAR")).isEqualTo(OracleText.class);
		assertThat(of("LONG")).isEqualTo(OracleText.class);
		assertThat(of("CLOB")).isEqualTo(OracleClob.class);
		assertThat(of("NCLOB")).isEqualTo(OracleClob.class);
		assertThat(of("UROWID")).isEqualTo(OracleRowid.class);
		assertThat(of("DATE")).isEqualTo(OracleDate.class);
		assertThat(of("TIMESTAMP(6)")).isEqualTo(OracleTimestamp.class);
		assertThat(of("TIMESTAMP(6) WITH TIME ZONE")).isEqualTo(OracleTimestampTz.class);
		assertThat(of("TIMESTAMP WITH LOCAL TIME ZONE")).isEqualTo(OracleTimestampTz.class);
		assertThat(of("INTERVAL DAY(2) TO SECOND(6)")).isEqualTo(OracleIntervalDs.class);
		assertThat(of("INTERVALYM")).isEqualTo(OracleIntervalYm.class);
		assertThat(of("RAW")).isEqualTo(OracleRaw.class);
		assertThat(of("LONG RAW")).isEqualTo(OracleRaw.class);
		assertThat(of("BLOB")).isEqualTo(OracleBlob.class);
		assertThat(of("PL/SQL BOOLEAN")).isEqualTo(OracleBoolean.class);
		assertThat(of("JSON")).isEqualTo(OracleOther.class);
		assertThat(of("XMLTYPE")).isEqualTo(OracleOther.class);
		assertThat(of("VECTOR")).isEqualTo(OracleOther.class);
	}

	@Test
	@DisplayName("a type with no rule of the families refuses nothing, as before")
	void other_refuses_nothing() {
		OracleType json = OracleType.of(OracleScalar.of("JSON"));
		for (OracleType.Direction direction : OracleType.Direction.values()) {
			assertThat(json.refusal(java.time.LocalTime.class, direction)).isNull();
		}
		assertThat(json.timeZoneRefusal(java.time.Instant.class)).isNull();
	}
}
