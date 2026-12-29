package io.github.rponte.penitent.internal.proxy;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.internal.convert.OracleBlob;
import io.github.rponte.penitent.internal.convert.OracleBoolean;
import io.github.rponte.penitent.internal.convert.OracleClob;
import io.github.rponte.penitent.internal.convert.OracleDate;
import io.github.rponte.penitent.internal.convert.OracleJson;
import io.github.rponte.penitent.internal.convert.OracleNumber;
import io.github.rponte.penitent.internal.convert.OracleText;
import io.github.rponte.penitent.internal.convert.OracleTimestamp;
import io.github.rponte.penitent.internal.convert.OracleTimestampTz;
import io.github.rponte.penitent.internal.convert.OracleType;
import io.github.rponte.penitent.json.PlsqlJson;

/**
 * A block's scalar has no dictionary type: the type its Java type maps to, as the block's plan is compiled (#601), the
 * one whose SQL code the block registered it with before.
 */
class BlockScalarTypesTest {

	private static OracleType of(Class<?> javaType) {
		return CallPlan.blockTypeOf(javaType, false);
	}

	@Test
	@DisplayName("each Java type maps to the family, and the SQL code, the block registered it with")
	void by_java_type() {
		assertThat(of(Boolean.class)).isInstanceOf(OracleBoolean.class);
		assertThat(of(boolean.class).sqlType()).isEqualTo(Jdbc.ORACLE_PLSQL_BOOLEAN);
		assertThat(of(PlsqlJson.class)).isInstanceOf(OracleJson.class);
		assertThat(of(PlsqlJson.class).sqlType()).isEqualTo(Jdbc.ORACLE_JSON);
		assertThat(of(LocalDate.class)).isInstanceOf(OracleDate.class);
		assertThat(of(java.sql.Date.class).sqlType()).isEqualTo(Types.DATE);
		assertThat(of(LocalDateTime.class)).isInstanceOf(OracleTimestamp.class);
		assertThat(of(LocalDateTime.class).sqlType()).isEqualTo(Types.TIMESTAMP);
		for (Class<?> zoned : new Class<?>[] { OffsetDateTime.class, ZonedDateTime.class, Instant.class }) {
			assertThat(of(zoned)).isInstanceOf(OracleTimestampTz.class);
			assertThat(of(zoned).sqlType()).isEqualTo(Jdbc.ORACLE_TIMESTAMPTZ);
		}
		for (Class<?> number : new Class<?>[] { Long.class, BigDecimal.class, Double.class, int.class, char.class }) {
			assertThat(of(number)).isInstanceOf(OracleNumber.class);
			assertThat(of(number).sqlType()).isEqualTo(Types.NUMERIC);
		}
		assertThat(of(java.sql.Clob.class)).isInstanceOf(OracleClob.class);
		assertThat(of(java.sql.Clob.class).sqlType()).isEqualTo(Types.CLOB);
		assertThat(of(java.sql.Blob.class)).isInstanceOf(OracleBlob.class);
		assertThat(of(java.sql.Blob.class).sqlType()).isEqualTo(Types.BLOB);
		for (Class<?> text : new Class<?>[] { String.class, java.util.UUID.class, Character.class }) {
			assertThat(of(text)).isInstanceOf(OracleText.class);
			assertThat(of(text).sqlType()).isEqualTo(Types.VARCHAR);
		}
	}

	@Test
	@DisplayName("a Boolean whose @PlsqlBoolean declares literals is a text, as the block binds and registers it")
	void boolean_with_literals_is_a_text() {
		assertThat(CallPlan.blockTypeOf(Boolean.class, true)).isInstanceOf(OracleText.class);
		assertThat(CallPlan.blockTypeOf(boolean.class, true).sqlType()).isEqualTo(Types.VARCHAR);
	}
}
