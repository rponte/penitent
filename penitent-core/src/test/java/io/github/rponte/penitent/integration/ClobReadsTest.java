package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.json.PlsqlJson;

/**
 * A {@code CLOB} or an {@code NCLOB} read into a Java type a text takes besides {@code String} is read from its text, as
 * a {@code VARCHAR2} is (#523): a number, a {@code Character}, an enum, a {@code UUID}, a {@code Boolean} by its
 * literals, a {@code PlsqlJson}. The driver's {@code Clob} was converted as an object, and the read failed after the
 * routine had run, with {@code cannot convert jdk.proxy2.$Proxy... to BigDecimal}.
 */
class ClobReadsTest extends OracleIntegrationTest {

	static final String TOKEN = "123e4567-e89b-12d3-a456-426614174000";

	enum Uf {
		SP, CE
	}

	record Longs(Long c, Long n) {
	}

	record Tokens(UUID c, UUID n) {
	}

	@PlsqlPackage("FIXTURE_CLOB_READS")
	interface Returns {
		@PlsqlRoutine("ECHO_CLOB")
		Long asLong(String p);

		@PlsqlRoutine("ECHO_CLOB")
		Integer asInteger(String p);

		@PlsqlRoutine("ECHO_CLOB")
		Short asShort(String p);

		@PlsqlRoutine("ECHO_CLOB")
		Byte asByte(String p);

		@PlsqlRoutine("ECHO_CLOB")
		BigInteger asBigInteger(String p);

		@PlsqlRoutine("ECHO_CLOB")
		BigDecimal asBigDecimal(String p);

		@PlsqlRoutine("ECHO_CLOB")
		Double asDouble(String p);

		@PlsqlRoutine("ECHO_CLOB")
		Float asFloat(String p);

		@PlsqlRoutine("ECHO_CLOB")
		Character asCharacter(String p);

		@PlsqlRoutine("ECHO_CLOB")
		Uf asEnum(String p);

		@PlsqlRoutine("ECHO_CLOB")
		UUID asUuid(String p);

		@PlsqlRoutine("ECHO_CLOB")
		Boolean asBoolean(String p);

		@PlsqlRoutine("ECHO_CLOB")
		PlsqlJson asJson(String p);

		@PlsqlRoutine("ECHO_NCLOB")
		Long nationalAsLong(String p);

		@PlsqlRoutine("ECHO_NCLOB")
		BigDecimal nationalAsBigDecimal(String p);

		@PlsqlRoutine("ECHO_NCLOB")
		Character nationalAsCharacter(String p);

		@PlsqlRoutine("ECHO_NCLOB")
		UUID nationalAsUuid(String p);

		@PlsqlRoutine("ECHO_NCLOB")
		Boolean nationalAsBoolean(String p);
	}

	@PlsqlPackage("FIXTURE_CLOB_READS")
	interface Paths {
		@PlsqlRoutine("GIVE")
		void giveLongs(String v, PlsqlOut<Long> p, PlsqlOut<Long> n);

		@PlsqlRoutine("GIVE")
		void giveTokens(String v, PlsqlOut<UUID> p, PlsqlOut<UUID> n);

		@PlsqlRoutine("INOUT_CLOB")
		void inoutLong(PlsqlOut<Long> p);

		@PlsqlRoutine("INOUT_CLOB")
		void inoutFlag(PlsqlOut<Boolean> p);

		@PlsqlRoutine("OBJ_OF")
		Longs objLongs(String v);

		@PlsqlRoutine("OBJ_OF")
		Tokens objTokens(String v);

		@PlsqlRoutine("LIST_OF")
		List<Long> listLongs(String v);

		@PlsqlRoutine("LIST_OF")
		List<UUID> listTokens(String v);

		@PlsqlRoutine("ROWS_OF")
		List<Longs> rowsLongs(String v);

		@PlsqlRoutine("ROWS_OF")
		List<Tokens> rowsTokens(String v);
	}

	private final Returns returns = pkg(Returns.class);

	private final Paths paths = pkg(Paths.class);

	@Test
	@DisplayName("a CLOB returned, into each type a text takes")
	void clob_return_value() {
		assertThat(returns.asLong(" 42 ")).isEqualTo(42L);
		assertThat(returns.asInteger("-7")).isEqualTo(-7);
		assertThat(returns.asShort("300")).isEqualTo((short) 300);
		assertThat(returns.asByte("12")).isEqualTo((byte) 12);
		assertThat(returns.asBigInteger("123456789012345678901234567890"))
				.isEqualTo(new BigInteger("123456789012345678901234567890"));
		assertThat(returns.asBigDecimal("1.50")).isEqualByComparingTo("1.5");
		assertThat(returns.asDouble("0.1")).isEqualTo(0.1d);
		assertThat(returns.asFloat("0.5")).isEqualTo(0.5f);
		assertThat(returns.asCharacter("x")).isEqualTo('x');
		assertThat(returns.asEnum("CE")).isEqualTo(Uf.CE);
		assertThat(returns.asUuid(TOKEN)).isEqualTo(UUID.fromString(TOKEN));
		assertThat(returns.asBoolean("Y")).isTrue();
		assertThat(returns.asBoolean("N")).isFalse();
		assertThat(returns.asJson("{\"a\":1}")).isEqualTo(PlsqlJson.of("{\"a\":1}"));
		assertThat(returns.asLong(null)).isNull();
	}

	@Test
	@DisplayName("an NCLOB returned, into a number, a Character, a UUID and a Boolean")
	void nclob_return_value() {
		assertThat(returns.nationalAsLong("42")).isEqualTo(42L);
		assertThat(returns.nationalAsBigDecimal("2.5")).isEqualByComparingTo("2.5");
		assertThat(returns.nationalAsCharacter("ç")).isEqualTo('ç');
		assertThat(returns.nationalAsUuid(TOKEN)).isEqualTo(UUID.fromString(TOKEN));
		assertThat(returns.nationalAsBoolean("Y")).isTrue();
	}

	@Test
	@DisplayName("an OUT and an IN OUT of CLOB and NCLOB")
	void outs() {
		PlsqlOut<Long> c = new PlsqlOut<>();
		PlsqlOut<Long> n = new PlsqlOut<>();
		paths.giveLongs("42", c, n);
		assertThat(c.get()).isEqualTo(42L);
		assertThat(n.get()).isEqualTo(42L);

		PlsqlOut<UUID> ct = new PlsqlOut<>();
		PlsqlOut<UUID> nt = new PlsqlOut<>();
		paths.giveTokens(TOKEN, ct, nt);
		assertThat(ct.get()).isEqualTo(UUID.fromString(TOKEN));
		assertThat(nt.get()).isEqualTo(UUID.fromString(TOKEN));

		PlsqlOut<Long> inout = PlsqlOut.of(42L);
		paths.inoutLong(inout);
		assertThat(inout.get()).isEqualTo(42L);
		PlsqlOut<Boolean> flag = PlsqlOut.of(true);
		paths.inoutFlag(flag);
		assertThat(flag.get()).isTrue();
	}

	@Test
	@DisplayName("an OBJECT's attribute, a collection's element and a cursor's column; a RECORD's CLOB field is #529's,"
			+ " which fails even into a String")
	void composites_and_cursor() {
		assertThat(paths.objLongs("42")).isEqualTo(new Longs(42L, 42L));
		assertThat(paths.objTokens(TOKEN)).isEqualTo(new Tokens(UUID.fromString(TOKEN), UUID.fromString(TOKEN)));
		assertThat(paths.listLongs("42")).containsExactly(42L, null);
		assertThat(paths.listTokens(TOKEN)).containsExactly(UUID.fromString(TOKEN), null);
		assertThat(paths.rowsLongs("42")).containsExactly(new Longs(42L, 42L));
		assertThat(paths.rowsTokens(TOKEN)).containsExactly(new Tokens(UUID.fromString(TOKEN), UUID.fromString(TOKEN)));
	}
}
