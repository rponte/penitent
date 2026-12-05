package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.any;
import static io.github.rponte.penitent.mock.PlsqlMocks.eq;
import static io.github.rponte.penitent.mock.PlsqlMocks.isNull;
import static io.github.rponte.penitent.mock.PlsqlMocks.never;
import static io.github.rponte.penitent.mock.PlsqlMocks.times;
import static io.github.rponte.penitent.mock.PlsqlMocks.verify;
import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.exception.PlsqlRoutineRaisedException;

/**
 * A stub matches an argument of an object type by value, and {@code verify} counts the calls by value (#259): every
 * attribute counts, a {@code NULL} attribute matching {@code NULL}, and an object that is {@code NULL} is not one
 * whose attributes are. The value is mapped as a call maps it, and the call is matched whether it came from Java or
 * from PL/SQL.
 */
class MatchCompositeArgumentsTest {

	@PlsqlPackage("FREIGHT_COMPOSITE_ARGS")
	interface Args {
		BigDecimal takesItem(FreightItem pItem);

		BigDecimal takesItemAndUf(FreightItem pItem, String pUf);

		BigDecimal takesBase(Base pBase);
	}

	@PlsqlPackage("FREIGHT_COMPOSITE_CALLS")
	interface Calls {
		BigDecimal itemFromPlsql(BigDecimal pId, String pUf);

		BigDecimal nullItemFromPlsql();
	}

	/** FREIGHT_ITEM_T. */
	record FreightItem(Long id, String uf) {
	}

	/** FREIGHT_BASE_T, an object type that is not final. */
	record Base(Long id) {
	}

	private static DataSource dataSource;

	private PlsqlMocks mocks;
	private Args args;

	@BeforeAll
	static void startDatabase() {
		dataSource = PlsqlMocks.wrap(TestDatabase.pool());
	}

	@BeforeEach
	void begin() {
		mocks = PlsqlMocks.on(dataSource);
		mocks.begin();
		args = PlsqlPackages.create(Args.class, dataSource);
	}

	@AfterEach
	void end() {
		mocks.end();
	}

	@Test
	@DisplayName("a stub answers only the object it was given, each attribute counting")
	void stub_by_value() {
		Args mock = mocks.mock(Args.class);

		when(mock.takesItem(new FreightItem(1L, "SP"))).thenReturn(BigDecimal.ONE);

		assertThat(args.takesItem(new FreightItem(1L, "SP"))).isEqualByComparingTo("1");
		assertNoStub(() -> args.takesItem(new FreightItem(1L, "CE")));
		assertNoStub(() -> args.takesItem(new FreightItem(2L, "SP")));
	}

	@Test
	@DisplayName("two stubs of the same routine answer each its own object")
	void two_stubs() {
		Args mock = mocks.mock(Args.class);

		when(mock.takesItem(new FreightItem(1L, "SP"))).thenReturn(BigDecimal.ONE);
		when(mock.takesItem(new FreightItem(2L, "CE"))).thenReturn(BigDecimal.TEN);

		assertThat(args.takesItem(new FreightItem(1L, "SP"))).isEqualByComparingTo("1");
		assertThat(args.takesItem(new FreightItem(2L, "CE"))).isEqualByComparingTo("10");
	}

	@Test
	@DisplayName("verify counts the calls with the object it was given, and never() one that was not sent")
	void verify_by_value() {
		Args mock = mocks.mock(Args.class);
		when(mock.takesItem(any())).thenReturn(BigDecimal.ONE);

		args.takesItem(new FreightItem(1L, "SP"));
		args.takesItem(new FreightItem(1L, "SP"));
		args.takesItem(new FreightItem(2L, "CE"));

		verify(mock, times(2)).takesItem(new FreightItem(1L, "SP"));
		verify(mock).takesItem(eq(new FreightItem(2L, "CE")));
		verify(mock, never()).takesItem(new FreightItem(1L, "CE"));
		assertThatThrownBy(() -> verify(mock).takesItem(new FreightItem(1L, "SP")))
				.isInstanceOf(AssertionError.class)
				.hasMessageContaining("was expected 1 time in this test, and was called 2 times");
	}

	@Test
	@DisplayName("an object matched with eq() beside a scalar matched by value or with any()")
	void beside_a_scalar() {
		Args mock = mocks.mock(Args.class);

		when(mock.takesItemAndUf(eq(new FreightItem(1L, "SP")), any())).thenReturn(BigDecimal.ONE);

		assertThat(args.takesItemAndUf(new FreightItem(1L, "SP"), "CE")).isEqualByComparingTo("1");
		assertNoStub(() -> args.takesItemAndUf(new FreightItem(1L, "RJ"), "CE"));
		verify(mock).takesItemAndUf(new FreightItem(1L, "SP"), "CE");
		verify(mock, never()).takesItemAndUf(new FreightItem(1L, "SP"), "SP");
		// the call no stub matched is recorded too
		verify(mock, times(2)).takesItemAndUf(any(), eq("CE"));
	}

	@Test
	@DisplayName("a NULL attribute matches NULL only, in a stub and in verify")
	void null_attribute() {
		Args mock = mocks.mock(Args.class);

		when(mock.takesItem(new FreightItem(1L, null))).thenReturn(BigDecimal.ONE);

		assertThat(args.takesItem(new FreightItem(1L, null))).isEqualByComparingTo("1");
		assertNoStub(() -> args.takesItem(new FreightItem(1L, "SP")));
		verify(mock).takesItem(new FreightItem(1L, null));
		verify(mock).takesItem(new FreightItem(1L, "SP"));
		verify(mock, never()).takesItem(new FreightItem(null, null));
	}

	@Test
	@DisplayName("an object that is NULL is not one whose attributes are, either way, in a stub and in verify")
	void null_object() {
		Args mock = mocks.mock(Args.class);

		when(mock.takesItem(isNull())).thenReturn(BigDecimal.ONE);
		when(mock.takesItem(new FreightItem(null, null))).thenReturn(BigDecimal.TEN);

		assertThat(args.takesItem(null)).isEqualByComparingTo("1");
		assertThat(args.takesItem(new FreightItem(null, null))).isEqualByComparingTo("10");
		verify(mock).takesItem(isNull());
		verify(mock).takesItem(eq(null));
		verify(mock).takesItem(new FreightItem(null, null));
	}

	@Test
	@DisplayName("a call from PL/SQL is matched by value, a NULL object included")
	void from_plsql() {
		Args mock = mocks.mock(Args.class);
		Calls calls = PlsqlPackages.create(Calls.class, dataSource);

		when(mock.takesItem(new FreightItem(1L, "SP"))).thenReturn(BigDecimal.ONE);
		when(mock.takesItem(isNull())).thenReturn(BigDecimal.TEN);

		assertThat(calls.itemFromPlsql(BigDecimal.ONE, "SP")).isEqualByComparingTo("1");
		assertThat(calls.nullItemFromPlsql()).isEqualByComparingTo("10");
		assertNoStub(() -> calls.itemFromPlsql(BigDecimal.ONE, "CE"));
		verify(mock).takesItem(new FreightItem(1L, "SP"));
		verify(mock).takesItem(new FreightItem(1L, "CE"));
		verify(mock).takesItem(isNull());
	}

	@Test
	@DisplayName("a failed verify shows each recorded object by its attributes, and a NULL one as null")
	void failure_shows_the_object() {
		Args mock = mocks.mock(Args.class);
		when(mock.takesItem(any())).thenReturn(BigDecimal.ONE);
		args.takesItem(new FreightItem(1L, "SP"));
		args.takesItem(new FreightItem(2L, null));
		args.takesItem(null);

		assertThatThrownBy(() -> verify(mock).takesItem(new FreightItem(1L, "CE")))
				.isInstanceOf(AssertionError.class)
				.hasMessageEndingWith("in order:\n  1. ({\"ID\":1,\"UF\":\"SP\"})\n  2. ({\"ID\":2,\"UF\":null})\n"
						+ "  3. (null)");
	}

	@Test
	@DisplayName("a call no stub matches names the object it received")
	void no_stub_shows_the_object() {
		Args mock = mocks.mock(Args.class);
		when(mock.takesItem(new FreightItem(1L, "SP"))).thenReturn(BigDecimal.ONE);

		assertThatThrownBy(() -> args.takesItem(new FreightItem(1L, "CE")))
				.isInstanceOf(PlsqlRoutineRaisedException.class)
				.hasMessageContaining("no stub matches the arguments [{\"ID\":1,\"UF\":\"CE\"}]; the stubs, the last first:"
						+ " [{\"ID\":1,\"UF\":\"SP\"}]");
	}

	@Test
	@DisplayName("an object type that is not final, whose value may be of a subtype, is matched with any() only, so far,"
			+ " and not recorded")
	void not_final() {
		Args mock = mocks.mock(Args.class);

		assertThatThrownBy(() -> when(mock.takesBase(new Base(1L))).thenReturn(BigDecimal.ONE))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("P_BASE is of OBJECT, which the mocks match with any() only, so far");
		when(mock.takesBase(any())).thenReturn(BigDecimal.ONE);
		args.takesBase(new Base(1L));
		assertThatThrownBy(() -> verify(mock, times(2)).takesBase(any()))
				.hasMessageEndingWith("in order:\n  1. ((not recorded))");
	}

	private static void assertNoStub(Runnable call) {
		assertThatThrownBy(call::run).isInstanceOfSatisfying(PlsqlRoutineRaisedException.class,
				e -> assertThat(e.getCode()).isEqualTo(20999));
	}
}
