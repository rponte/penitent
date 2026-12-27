package io.github.rponte.penitent.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.sql.SQLException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.json.PlsqlJson;
import io.github.rponte.penitent.PlsqlPackages;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A block's {@code JSON} parameter refused by the driver while binding it, at a limit of its OSON encoding (#140), as a
 * routine's is (#600): driver 23's {@code ORA-26300} to {@code ORA-26399}, driver 21's {@code ORA-17001}, and a runtime
 * exception, each a {@code PlsqlMappingException} naming the parameter, with the driver's message and its exception as
 * the cause. Any other failure goes as it is. The driver fails on demand, through {@link FailingDriver}.
 */
class BlockJsonRefusalsTest extends OracleIntegrationTest {

	private static final int DRIVER_MAJOR_VERSION = new oracle.jdbc.OracleDriver().getMajorVersion();

	interface Blocks {
		@PlsqlBlock("begin :result := json_value(:doc, '$.sku'); end;")
		String skuOf(PlsqlJson doc);
	}

	private static final PlsqlJson DOC = PlsqlJson.of("{\"sku\":\"MOUSE-81\"}");

	private final FailingDriver driver = new FailingDriver(DATA_SOURCE);

	private Blocks blocks;

	@BeforeEach
	void blocks() {
		assumeTrue(DATABASE_MAJOR_VERSION >= 21 && DRIVER_MAJOR_VERSION >= 21,
				"a block binds Oracle's JSON type from 21c on, with driver 21 or later");
		blocks = PlsqlPackages.create(Blocks.class, driver.dataSource());
		assertThat(blocks.skuOf(DOC)).isEqualTo("MOUSE-81");
	}

	@Test
	@DisplayName("driver 23's JSON codes, such as ORA-26338 for a key above 65,535 bytes, a mapping failure naming the"
			+ " block's parameter")
	void driver_23_json_codes() {
		SQLException keyTooLong = new SQLException("ORA-26338: The keys of a JSON object may not exceed 65,535 bytes",
				"99999", 26338);
		driver.failAt("CallableStatement", "setObject", keyTooLong);

		assertThatThrownBy(() -> blocks.skuOf(DOC))
				.isExactlyInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("parameter doc is Oracle's JSON type, and the driver refused the text while binding"
						+ " it, at a limit of its own: SQLException: ORA-26338: The keys of a JSON object may not exceed"
						+ " 65,535 bytes")
				.hasCause(keyTooLong);
		assertThat(driver.fired()).isTrue();
	}

	@Test
	@DisplayName("driver 21's internal error, ORA-17001, a mapping failure naming the block's parameter")
	void driver_21_internal_error() {
		SQLException keyTooLong = new SQLException("the UTF-8 encoded key length must not be greater than 256 bytes",
				"99999", 17001);
		driver.failAt("CallableStatement", "setObject", keyTooLong);

		assertThatThrownBy(() -> blocks.skuOf(DOC))
				.isExactlyInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("parameter doc is Oracle's JSON type, and the driver refused the text while binding"
						+ " it, at a limit of its own: SQLException: the UTF-8 encoded key length")
				.hasCause(keyTooLong);
	}

	@Test
	@DisplayName("a runtime exception of the driver, such as driver 21's ArrayIndexOutOfBoundsException at 10,000 levels"
			+ " of nesting, a mapping failure naming the block's parameter")
	void runtime_exception() {
		ArrayIndexOutOfBoundsException deep = new ArrayIndexOutOfBoundsException("Index -128 out of bounds for length 256");
		driver.failAt("CallableStatement", "setObject", deep);

		assertThatThrownBy(() -> blocks.skuOf(DOC))
				.isExactlyInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("parameter doc is Oracle's JSON type, and the driver refused the text while binding"
						+ " it, at a limit of its own: ArrayIndexOutOfBoundsException: Index -128 out of bounds for length"
						+ " 256")
				.hasRootCauseInstanceOf(ArrayIndexOutOfBoundsException.class);
	}

	@Test
	@DisplayName("any other failure while binding is not the driver's JSON, and is not a mapping failure: a closed"
			+ " statement, say")
	void other_failures() {
		driver.failAt("CallableStatement", "setObject", new SQLException("Closed Statement", "99999", 17009));

		assertThatThrownBy(() -> blocks.skuOf(DOC))
				.isNotInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("Closed Statement");
	}
}
