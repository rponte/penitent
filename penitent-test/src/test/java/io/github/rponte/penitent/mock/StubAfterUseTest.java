package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Types;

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
 * A stub made, or a script applied, after the test used a package with state recompiles its body, and Oracle
 * discards the package's state in every session that used it: the next call there fails once with
 * {@code ORA-04068}, which is measured on 23ai, 21c and 19c (#57). The mocks do not retry it, which would hide the state
 * lost: they say why it failed, and what to do, keeping the error's code and the original as the cause. A package
 * without state is not affected.
 */
class StubAfterUseTest {

	@PlsqlPackage("FREIGHT_BATCH")
	interface Batch {
		void openBatch(BigDecimal pId);

		BigDecimal addItem(String pUf);

		BigDecimal quote(String pUf);
	}

	@PlsqlPackage("FREIGHTS")
	interface Freights {
		BigDecimal calculate(String pOrigin, String pDestination);
	}

	@PlsqlPackage("CHECKOUT")
	interface Checkout {
		BigDecimal total(String pOrigin, String pDestination);
	}

	@PlsqlPackage("FREIGHT_COMPOSITE_ARGS")
	interface Stateless {
		BigDecimal takesItemAndUf(Item pItem, String pUf);
	}

	/** FREIGHT_ITEM_T. */
	record Item(Long id, String uf) {
	}

	private static final String WHY = "because the mocks recompiled PENITENT_IT_MOCKS.FREIGHT_BATCH in this test, for ";
	private static final String WHAT_TO_DO = "Make the stubs, and apply the scripts, before the test acts";

	private static DataSource dataSource;

	private PlsqlMocks mocks;
	private Connection session;

	@BeforeAll
	static void startDatabase() {
		dataSource = PlsqlMocks.wrap(TestDatabase.pool());
	}

	@BeforeEach
	void begin() throws SQLException {
		mocks = PlsqlMocks.on(dataSource);
		mocks.begin();
		// one session for the whole test, as a test transaction holds one: the one that used the package
		session = dataSource.getConnection();
	}

	@AfterEach
	void end() throws SQLException {
		session.close();
		mocks.end();
	}

	private <T> T inSession(Class<T> type) {
		return PlsqlPackages.using(PlsqlPackages.create(type, dataSource), session);
	}

	@Test
	@DisplayName("the issue's example: a batch opened, a stub of another routine of the package, and the call that"
			+ " reads the batch fails saying why; the state is lost, so the next one finds no batch")
	void a_stub_after_the_package_was_used() {
		Batch mock = mocks.mock(Batch.class);
		Batch batch = inSession(Batch.class);
		batch.openBatch(new BigDecimal("7"));
		assertThat(batch.addItem("SP")).isEqualByComparingTo("7");

		when(mock.quote("SP")).thenReturn(BigDecimal.TEN);

		assertThatThrownBy(() -> batch.addItem("CE"))
				.hasMessageContaining("ORA-04068")
				.hasMessageContaining(WHY + "the stub of PENITENT_IT_MOCKS.FREIGHT_BATCH.QUOTE")
				.hasMessageContaining("after this session had used it")
				.hasMessageContaining(WHAT_TO_DO);
		assertThatThrownBy(() -> batch.addItem("CE")).isInstanceOfSatisfying(PlsqlRoutineRaisedException.class,
				e -> assertThat(e.getCode()).isEqualTo(20057));
		assertThat(batch.quote("SP")).isEqualByComparingTo("10");
	}

	@Test
	@DisplayName("a stub refused after the package was used recompiles the body back as it was: the same, saying so")
	void a_refused_stub_after_the_package_was_used() {
		Batch mock = mocks.mock(Batch.class);
		Batch batch = inSession(Batch.class);
		batch.openBatch(new BigDecimal("7"));

		assertThatThrownBy(() -> when(mock.quote("SP")).thenRaise(PlsqlError.declared("FREIGHT_BATCH", "NO_SUCH_ERROR")))
				.isInstanceOf(IllegalStateException.class);

		assertThatThrownBy(() -> batch.addItem("SP"))
				.hasMessageContaining(WHY + "the stub of PENITENT_IT_MOCKS.FREIGHT_BATCH.QUOTE that was refused, the body"
						+ " compiled back as it was")
				.hasMessageContaining(WHAT_TO_DO);
	}

	@Test
	@DisplayName("plain JDBC through the wrapped DataSource: the same, its code and the original as the cause kept")
	void plain_jdbc() throws SQLException {
		Batch mock = mocks.mock(Batch.class);
		try (CallableStatement open = session.prepareCall("{call freight_batch.open_batch(?)}")) {
			open.setInt(1, 7);
			open.execute();
		}
		when(mock.quote("SP")).thenReturn(BigDecimal.TEN);

		try (CallableStatement add = session.prepareCall("{? = call freight_batch.add_item(?)}")) {
			add.registerOutParameter(1, Types.NUMERIC);
			add.setString(2, "SP");
			assertThatThrownBy(add::execute).isInstanceOfSatisfying(SQLException.class, e -> {
				assertThat(e.getErrorCode()).isEqualTo(4068);
				assertThat(e.getMessage()).contains(WHY + "the stub of PENITENT_IT_MOCKS.FREIGHT_BATCH.QUOTE")
						.contains(WHAT_TO_DO);
				assertThat(e.getCause()).isInstanceOfSatisfying(SQLException.class,
						cause -> assertThat(cause.getErrorCode()).isEqualTo(4068));
			});
		}
	}

	@Test
	@DisplayName("a call from PL/SQL, through a package that is not recompiled, names the one that was")
	void from_plsql() {
		Freights mock = mocks.mock(Freights.class);
		when(mock.calculate("SP", "CE")).thenReturn(BigDecimal.ONE);
		Checkout checkout = inSession(Checkout.class);
		assertThat(checkout.total("SP", "CE")).isEqualByComparingTo("101");

		when(mock.calculate("RJ", "BA")).thenReturn(BigDecimal.TEN);

		assertThatThrownBy(() -> checkout.total("RJ", "BA"))
				.hasMessageContaining("because the mocks recompiled PENITENT_IT_MOCKS.FREIGHTS in this test, for the stub"
						+ " of PENITENT_IT_MOCKS.FREIGHTS.CALCULATE")
				.hasMessageContaining(WHAT_TO_DO);
		assertThat(checkout.total("RJ", "BA")).isEqualByComparingTo("110");
	}

	@Test
	@DisplayName("a script applied after the package was used: the same, naming the script")
	void a_script_after_the_package_was_used() {
		Batch batch = inSession(Batch.class);
		batch.openBatch(new BigDecimal("7"));

		mocks.applyScript("/mocks/freight-batch-quote.sql");

		assertThatThrownBy(() -> batch.addItem("SP"))
				.hasMessageContaining(WHY + "the script /mocks/freight-batch-quote.sql")
				.hasMessageContaining(WHAT_TO_DO);
		assertThat(batch.quote("SP")).isEqualByComparingTo("1");
	}

	@Test
	@DisplayName("a package without state is not affected: a stub after it was used answers the next call")
	void a_package_without_state() {
		Stateless mock = mocks.mock(Stateless.class);
		Stateless args = inSession(Stateless.class);
		when(mock.takesItemAndUf(PlsqlMocks.any(), PlsqlMocks.eq("SP"))).thenReturn(BigDecimal.ONE);
		assertThat(args.takesItemAndUf(new Item(1L, "SP"), "SP")).isEqualByComparingTo("1");

		when(mock.takesItemAndUf(PlsqlMocks.any(), PlsqlMocks.eq("CE"))).thenReturn(BigDecimal.TEN);

		assertThat(args.takesItemAndUf(new Item(1L, "SP"), "CE")).isEqualByComparingTo("10");
	}

	@Test
	@DisplayName("stubs made before the test acts never meet it")
	void stubs_first() {
		Batch mock = mocks.mock(Batch.class);
		when(mock.quote("SP")).thenReturn(BigDecimal.TEN);
		when(mock.quote("CE")).thenReturn(BigDecimal.ONE);
		Batch batch = inSession(Batch.class);

		batch.openBatch(new BigDecimal("7"));
		assertThat(batch.quote("SP")).isEqualByComparingTo("10");
		assertThat(batch.addItem("SP")).isEqualByComparingTo("7");
		assertThat(batch.quote("CE")).isEqualByComparingTo("1");
	}
}
