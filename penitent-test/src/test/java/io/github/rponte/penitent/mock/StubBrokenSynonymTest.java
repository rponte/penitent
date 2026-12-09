package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.math.BigDecimal;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.exception.PlsqlMappingException;

/**
 * A stub of a package through a synonym of a name that is not there (#75): refused as the call is, saying where the
 * synonym points, not as if the synonym were not there.
 */
class StubBrokenSynonymTest {

	@PlsqlPackage("SBS_BROKEN_SYN")
	interface Broken {
		BigDecimal answer();
	}

	private static DataSource dataSource;

	private PlsqlMocks mocks;

	@BeforeAll
	static void startDatabase() {
		DataSource pool = TestDatabase.pool();
		TestDatabase.execute(pool,
				"CREATE OR REPLACE SYNONYM sbs_broken_syn FOR sbs_nothing_there_pkg");
		dataSource = PlsqlMocks.wrap(pool);
	}

	@BeforeEach
	void begin() {
		mocks = PlsqlMocks.on(dataSource);
		mocks.begin();
	}

	@AfterEach
	void end() {
		mocks.end();
	}

	@Test
	@DisplayName("a stub of a synonym of a package that is not there: refused saying where it points")
	void stub() {
		Throwable thrown = catchThrowable(() -> {
			Broken mock = mocks.mock(Broken.class);
			when(mock.answer()).thenReturn(BigDecimal.ONE);
		});
		assertThat(thrown).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("SBS_BROKEN_SYN is a synonym of ")
				.hasMessageContaining(".SBS_NOTHING_THERE_PKG, which is not a package this user may use")
				.hasMessageNotContaining("does not exist or is not visible");
	}
}
