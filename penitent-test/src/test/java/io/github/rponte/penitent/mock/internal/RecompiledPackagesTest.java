package io.github.rponte.penitent.mock.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.SQLException;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Which {@code ORA-04068} the mocks explain (#57): only one for a package they recompiled in the test. */
class RecompiledPackagesTest {

	private static final String DISCARDED = "ORA-04068: existing state of packages has been discarded\n"
			+ "ORA-04061: existing state of package body \"SHOP.BATCH\" has been invalidated\n"
			+ "ORA-04065: not executed, altered or dropped package body \"SHOP.BATCH\"\n"
			+ "ORA-06508: PL/SQL: could not find program unit being called: \"SHOP.BATCH\"";

	@Test
	@DisplayName("a package the mocks recompiled: explained, with the code, the SQL state and the original kept")
	void recompiled_by_the_mocks() {
		SQLException original = new SQLException(DISCARDED, "72000", 4068);

		SQLException explained = EditionDataSource.explained(original, Map.of("SHOP.BATCH", "the stub of SHOP.BATCH.QUOTE"));

		assertThat(explained.getMessage()).startsWith("ORA-04068: existing state of packages has been discarded,"
				+ " because the mocks recompiled SHOP.BATCH in this test, for the stub of SHOP.BATCH.QUOTE, after this"
				+ " session had used it.")
				.contains("Make the stubs, and apply the scripts, before the test acts")
				.endsWith(DISCARDED);
		assertThat(explained.getErrorCode()).isEqualTo(4068);
		assertThat(explained.getSQLState()).isEqualTo("72000");
		assertThat((Object) explained.getCause()).isSameAs(original);
	}

	@Test
	@DisplayName("a package the mocks did not recompile, or another error: as it was")
	void anything_else() {
		SQLException discarded = new SQLException(DISCARDED, "72000", 4068);
		SQLException other = new SQLException("ORA-01403: no data found", "02000", 1403);

		assertThat((Object) EditionDataSource.explained(discarded, Map.of("SHOP.OTHER", "the stub of SHOP.OTHER.X")))
				.isSameAs(discarded);
		assertThat((Object) EditionDataSource.explained(discarded, Map.of())).isSameAs(discarded);
		assertThat((Object) EditionDataSource.explained(other, Map.of("SHOP.BATCH", "the stub of SHOP.BATCH.QUOTE")))
				.isSameAs(other);
	}
}
