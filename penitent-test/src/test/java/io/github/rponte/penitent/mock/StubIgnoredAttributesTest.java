package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.any;
import static io.github.rponte.penitent.mock.PlsqlMocks.doNothing;
import static io.github.rponte.penitent.mock.PlsqlMocks.eq;
import static io.github.rponte.penitent.mock.PlsqlMocks.never;
import static io.github.rponte.penitent.mock.PlsqlMocks.out;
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

/**
 * A stub of a routine whose object type a class maps with {@link PlsqlIgnoreAttributes} (#178). The direction is the
 * routine's, not the one of how the mocks write a value: what a stub answers with, returned or set in an {@code OUT},
 * is the routine's output, which the caller reads, so it is not refused, and the attributes the class ignores go
 * {@code NULL}; an {@code IN} is matched with {@code any()}, as any composite is, and nothing is written. A call that
 * sends the class, from the application, is refused all the same, stubbed or not: the mocks do not hide what
 * production would do.
 */
class StubIgnoredAttributesTest {

	/** FREIGHT_ITEM_T without its UF. */
	@PlsqlIgnoreAttributes("UF")
	record OnlyId(Long id) {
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
}
