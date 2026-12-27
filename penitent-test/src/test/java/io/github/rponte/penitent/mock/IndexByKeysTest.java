package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.doNothing;
import static io.github.rponte.penitent.mock.PlsqlMocks.eq;
import static io.github.rponte.penitent.mock.PlsqlMocks.out;
import static io.github.rponte.penitent.mock.PlsqlMocks.verify;
import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlOut;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.PlsqlRoutine;
import io.github.rponte.penitent.exception.PlsqlRoutineRaisedException;

/**
 * An {@code INDEX BY PLS_INTEGER} with its keys (#227), which a stub returns and sets as an {@code OUT}, a {@code Map}
 * with its keys or a {@code List} from 1, and which a stub matches, and verify counts, by its keys and values, as an
 * {@code IN} and an {@code IN OUT}. The real routines fail, so a test passes only through the mock.
 */
class IndexByKeysTest {

	/** FREIGHT_INDEX_BY.STOP_T. */
	record Stop(Long id, String uf) {
	}

	@PlsqlPackage("FREIGHT_INDEX_BY")
	interface Freights {
		Map<Integer, BigDecimal> qtyOf(BigDecimal pId);

		@PlsqlRoutine("QTY_OF")
		List<BigDecimal> qtyListOf(BigDecimal pId);

		void loadQty(BigDecimal pId, PlsqlOut<Map<Integer, BigDecimal>> pQty);

		Map<Integer, Stop> stopsOf(BigDecimal pId);

		BigDecimal takesQty(Map<Integer, BigDecimal> pQty);

		@PlsqlRoutine("TAKES_QTY")
		BigDecimal takesQtyList(List<BigDecimal> pQty);

		BigDecimal takesStops(Map<Integer, Stop> pStops);

		void addQty(PlsqlOut<Map<Integer, BigDecimal>> pQty);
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

	private static Map<Integer, BigDecimal> sparse() {
		Map<Integer, BigDecimal> map = new LinkedHashMap<>();
		map.put(-5, BigDecimal.valueOf(9));
		map.put(7, BigDecimal.valueOf(3));
		map.put(8, null);
		map.put(42, BigDecimal.ONE);
		return map;
	}

	@Test
	@DisplayName("a stub returns a Map with its sparse and negative keys, and a List, read from 1")
	void returned() {
		Freights mock = mocks.mock(Freights.class);
		when(mock.qtyOf(BigDecimal.ONE)).thenReturn(sparse());
		when(mock.qtyOf(BigDecimal.TEN)).thenReturn(Map.of());
		when(mock.qtyListOf(new BigDecimal("2"))).thenReturn(List.of(BigDecimal.TEN, BigDecimal.ONE));

		assertThat(freights.qtyOf(BigDecimal.ONE)).containsExactlyEntriesOf(sparse());
		assertThat(freights.qtyOf(BigDecimal.TEN)).isEmpty();
		assertThat(freights.qtyListOf(new BigDecimal("2"))).containsExactly(BigDecimal.TEN, BigDecimal.ONE);
		assertThat(freights.qtyOf(new BigDecimal("2"))).containsExactly(Map.entry(1, BigDecimal.TEN),
				Map.entry(2, BigDecimal.ONE));
	}

	@Test
	@DisplayName("a stub sets one as an OUT, and returns one of a package RECORD")
	void out_and_records() {
		Freights mock = mocks.mock(Freights.class);
		doNothing().when(mock).loadQty(eq(BigDecimal.ONE), out(sparse()));
		Map<Integer, Stop> stops = new LinkedHashMap<>();
		stops.put(3, new Stop(1L, "SP"));
		stops.put(10, new Stop(2L, null));
		when(mock.stopsOf(BigDecimal.ONE)).thenReturn(stops);

		PlsqlOut<Map<Integer, BigDecimal>> qty = new PlsqlOut<>();
		freights.loadQty(BigDecimal.ONE, qty);
		assertThat(qty.get()).containsExactlyEntriesOf(sparse());
		assertThat(freights.stopsOf(BigDecimal.ONE)).containsExactlyEntriesOf(stops);
	}

	@Test
	@DisplayName("a stub matches one by its keys and values, a List by its own from 1, and verify counts it")
	void matched() {
		Freights mock = mocks.mock(Freights.class);
		when(mock.takesQty(sparse())).thenReturn(BigDecimal.ONE);
		when(mock.takesQtyList(List.of(BigDecimal.TEN))).thenReturn(BigDecimal.TEN);
		Map<Integer, Stop> stops = Map.of(3, new Stop(1L, "SP"));
		when(mock.takesStops(stops)).thenReturn(new BigDecimal("3"));

		assertThat(freights.takesQty(sparse())).isEqualByComparingTo("1");
		assertThat(freights.takesQty(Map.of(1, BigDecimal.TEN))).isEqualByComparingTo("10");
		assertThat(freights.takesStops(stops)).isEqualByComparingTo("3");
		Map<Integer, BigDecimal> otherKeys = new LinkedHashMap<>(sparse());
		otherKeys.remove(42);
		otherKeys.put(41, BigDecimal.ONE);
		for (Map<Integer, BigDecimal> other : List.of(otherKeys, Map.of(1, BigDecimal.ONE), Map.<Integer, BigDecimal>of())) {
			assertThatThrownBy(() -> freights.takesQty(other)).isInstanceOfSatisfying(PlsqlRoutineRaisedException.class,
					e -> assertThat(e.getCode()).isEqualTo(20999));
		}
		verify(mock).takesQty(sparse());
		verify(mock).takesQtyList(List.of(BigDecimal.TEN));
		verify(mock).takesStops(stops);
	}

	@Test
	@DisplayName("an IN OUT, set to what comes out, whatever went in, as a composite's is")
	void in_out() {
		Freights mock = mocks.mock(Freights.class);
		Map<Integer, BigDecimal> after = new LinkedHashMap<>();
		after.put(7, BigDecimal.valueOf(3));
		after.put(100, BigDecimal.valueOf(5));
		// a composite IN OUT is not matched by what came in so far, an INDEX BY's neither
		doNothing().when(mock).addQty(out(after));

		PlsqlOut<Map<Integer, BigDecimal>> qty = PlsqlOut.of(Map.of(7, BigDecimal.valueOf(3)));
		freights.addQty(qty);
		assertThat(qty.get()).containsExactly(Map.entry(7, BigDecimal.valueOf(3)), Map.entry(100, BigDecimal.valueOf(5)));
	}
}
