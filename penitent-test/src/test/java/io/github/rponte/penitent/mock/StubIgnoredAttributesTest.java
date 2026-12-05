package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.any;
import static io.github.rponte.penitent.mock.PlsqlMocks.doNothing;
import static io.github.rponte.penitent.mock.PlsqlMocks.eq;
import static io.github.rponte.penitent.mock.PlsqlMocks.eqIgnoringFields;
import static io.github.rponte.penitent.mock.PlsqlMocks.never;
import static io.github.rponte.penitent.mock.PlsqlMocks.out;
import static io.github.rponte.penitent.mock.PlsqlMocks.times;
import static io.github.rponte.penitent.mock.PlsqlMocks.verify;
import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.List;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlIgnoreAttributes;
import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.exception.PlsqlMappingException;
import io.github.rponte.penitent.exception.PlsqlRoutineRaisedException;

/**
 * A stub of a routine whose object type a class maps with {@link PlsqlIgnoreAttributes} (#178). The direction is the
 * routine's, not the one of how the mocks write a value: what a stub answers with, returned or set in an {@code OUT},
 * is the routine's output, which the caller reads, so it is not refused, and the attributes the class ignores go
 * {@code NULL}. A call that sends the class, from the application, is refused all the same, stubbed or not: the mocks
 * do not hide what production would do.
 *
 * <p>An {@code IN} matched by value (#259) is compared but for the attributes the class ignores, at any depth,
 * {@code writesNull} or not (#322): the class says nothing of them, so neither does the test. A call from Java sends
 * {@code NULL} there, and one from PL/SQL may fill them; both match, and a failed verify shows what each sent.
 */
class StubIgnoredAttributesTest {

	/** FREIGHT_ITEM_T without its UF. */
	@PlsqlIgnoreAttributes("UF")
	record OnlyId(Long id) {
	}

	/** FREIGHT_ITEM_T without its UF, sent with NULL there. */
	@PlsqlIgnoreAttributes(value = "UF", writesNull = true)
	record SentWithoutUf(Long id) {
	}

	@PlsqlPackage("FREIGHT_COMPOSITE_ARGS")
	interface Args {
		BigDecimal takesItem(SentWithoutUf pItem);

		BigDecimal takesItems(List<SentWithoutUf> pItems);
	}

	@PlsqlPackage("FREIGHT_COMPOSITE_ARGS")
	interface ReadOnlyArgs {
		BigDecimal takesItem(OnlyId pItem);

		BigDecimal takesShipment(Shipment pShipment);
	}

	@PlsqlPackage("FREIGHT_COMPOSITE_CALLS")
	interface Calls {
		BigDecimal itemFromPlsql(BigDecimal pId, String pUf);

		BigDecimal sparseItemsFromPlsql();

		BigDecimal shipmentFromPlsql(String pCode);
	}

	/** FREIGHT_SHIPMENT_T, its items read without their UF. */
	record Shipment(String code, OnlyId item, List<OnlyId> items, List<String> tags, List<BigDecimal> codes) {
	}

	@PlsqlPackage("FREIGHTS")
	interface Freights {
		OnlyId itemOf(BigDecimal pId);

		void loadItem(BigDecimal pId, PlsqlOut<OnlyId> pItem);

		Shipment shipmentOf(String pCode);

		void register(OnlyId pItem);
	}

	/** PL/SQL that calls the stubbed routine, and reads the attribute the class ignores. */
	interface FromPlsql {
		@PlsqlBlock("begin :result := nvl(freights.item_of(1).uf, 'NULL'); end;")
		String ufOfItem();
	}

	private static DataSource dataSource;

	private PlsqlMocks mocks;
	private Freights freights;

	@BeforeAll
	static void startDatabase() {
		dataSource = PlsqlMocks.wrap(TestDatabase.pool());
	}

	@BeforeEach
	void begin() {
		mocks = PlsqlMocks.on(dataSource);
		mocks.begin();
		freights = PlsqlPackages.create(Freights.class, dataSource);
	}

	@AfterEach
	void end() {
		mocks.end();
	}

	@Test
	@DisplayName("a stub returns it: read back, and PL/SQL calling the stub gets NULL in the attribute ignored")
	void returned() {
		Freights mock = mocks.mock(Freights.class);

		when(mock.itemOf(new BigDecimal("1"))).thenReturn(new OnlyId(1L));

		assertThat(freights.itemOf(new BigDecimal("1"))).isEqualTo(new OnlyId(1L));
		assertThat(PlsqlPackages.create(FromPlsql.class, dataSource).ufOfItem()).isEqualTo("NULL");
	}

	@Test
	@DisplayName("a stub sets it in an OUT: read back")
	void out_parameter() {
		Freights mock = mocks.mock(Freights.class);

		doNothing().when(mock).loadItem(eq(new BigDecimal("5")), out(new OnlyId(5L)));

		PlsqlOut<OnlyId> item = new PlsqlOut<>();
		freights.loadItem(new BigDecimal("5"), item);
		assertThat(item.get()).isEqualTo(new OnlyId(5L));
	}

	@Test
	@DisplayName("a stub returns it nested, as an attribute and in a collection: read back")
	void nested() {
		Freights mock = mocks.mock(Freights.class);
		Shipment shipment = new Shipment("S1", new OnlyId(1L), List.of(new OnlyId(2L), new OnlyId(3L)), List.of("x"),
				List.of(BigDecimal.TEN));

		when(mock.shipmentOf("S1")).thenReturn(shipment);

		assertThat(freights.shipmentOf("S1")).isEqualTo(shipment);
	}

	@Test
	@DisplayName("an IN of it, matched with any(): the stub is made, and the application's call is refused all the same")
	void in_parameter() {
		Freights mock = mocks.mock(Freights.class);

		doNothing().when(mock).register(any());

		assertThatThrownBy(() -> freights.register(new OnlyId(1L))).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("OnlyId ignores UF of");
		verify(mock, never()).register(any());
	}

	@Test
	@DisplayName("an IN of a class that declares writesNull, matched by value with NULL in what it ignores, as a call"
			+ " from Java sends it, alone or in a collection")
	void in_by_value_writing_null() {
		Args mock = mocks.mock(Args.class);
		Args args = PlsqlPackages.create(Args.class, dataSource);

		when(mock.takesItem(new SentWithoutUf(1L))).thenReturn(BigDecimal.ONE);
		when(mock.takesItems(List.of(new SentWithoutUf(1L), new SentWithoutUf(2L)))).thenReturn(BigDecimal.TEN);

		assertThat(args.takesItem(new SentWithoutUf(1L))).isEqualByComparingTo("1");
		assertThat(args.takesItems(List.of(new SentWithoutUf(1L), new SentWithoutUf(2L)))).isEqualByComparingTo("10");
		verify(mock).takesItem(new SentWithoutUf(1L));
		verify(mock, never()).takesItem(new SentWithoutUf(2L));
		verify(mock).takesItems(List.of(new SentWithoutUf(1L), new SentWithoutUf(2L)));
	}

	@Test
	@DisplayName("a call from PL/SQL that fills what the class ignores matches the value, alone or in a collection, and"
			+ " a failed verify shows what it sent")
	void in_by_value_from_plsql_filling_what_is_ignored() {
		Args mock = mocks.mock(Args.class);
		Calls calls = PlsqlPackages.create(Calls.class, dataSource);
		when(mock.takesItem(new SentWithoutUf(1L))).thenReturn(BigDecimal.ONE);
		when(mock.takesItems(List.of(new SentWithoutUf(1L), new SentWithoutUf(3L)))).thenReturn(BigDecimal.TEN);

		assertThat(calls.itemFromPlsql(BigDecimal.ONE, "SP")).isEqualByComparingTo("1");
		assertThat(calls.itemFromPlsql(BigDecimal.ONE, null)).isEqualByComparingTo("1");
		assertThatThrownBy(() -> calls.itemFromPlsql(new BigDecimal("2"), "SP"))
				.isInstanceOfSatisfying(PlsqlRoutineRaisedException.class, e -> assertThat(e.getCode()).isEqualTo(20999));
		assertThat(calls.sparseItemsFromPlsql()).isEqualByComparingTo("10");
		verify(mock, times(2)).takesItem(new SentWithoutUf(1L));
		verify(mock).takesItems(List.of(new SentWithoutUf(1L), new SentWithoutUf(3L)));
		assertThatThrownBy(() -> verify(mock).takesItem(new SentWithoutUf(3L)))
				.hasMessageEndingWith("in order:\n  1. ({\"ID\":1,\"UF\":\"SP\"})\n  2. ({\"ID\":1,\"UF\":null})\n"
						+ "  3. ({\"ID\":2,\"UF\":\"SP\"})");
	}

	@Test
	@DisplayName("an IN of a class that does not declare writesNull is matched by value all the same, but for what it"
			+ " ignores, nested and in a collection, and with eqIgnoringFields; the application's own call is still"
			+ " refused")
	void in_by_value_not_sendable() {
		ReadOnlyArgs mock = mocks.mock(ReadOnlyArgs.class);
		Calls calls = PlsqlPackages.create(Calls.class, dataSource);

		when(mock.takesItem(new OnlyId(1L))).thenReturn(BigDecimal.ONE);
		when(mock.takesShipment(eqIgnoringFields(new Shipment("S1", new OnlyId(1L), List.of(new OnlyId(1L),
				new OnlyId(2L)), null, List.of(BigDecimal.ONE, new BigDecimal("2"))), "tags"))).thenReturn(BigDecimal.TEN);

		assertThat(calls.itemFromPlsql(BigDecimal.ONE, null)).isEqualByComparingTo("1");
		assertThat(calls.itemFromPlsql(BigDecimal.ONE, "SP")).isEqualByComparingTo("1");
		assertThat(calls.shipmentFromPlsql("S1")).isEqualByComparingTo("10");
		verify(mock, times(2)).takesItem(new OnlyId(1L));
		verify(mock, never()).takesItem(new OnlyId(2L));
		verify(mock).takesShipment(eqIgnoringFields(new Shipment("S1", new OnlyId(1L), List.of(new OnlyId(1L),
				new OnlyId(2L)), null, List.of(BigDecimal.ONE, new BigDecimal("2"))), "tags"));
		assertThatThrownBy(() -> PlsqlPackages.create(ReadOnlyArgs.class, dataSource).takesItem(new OnlyId(1L)))
				.isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("OnlyId ignores UF of");
	}
}
