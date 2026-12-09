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
 * A stub of a package behind a database link, which the core does not follow (#75): refused as the call is, saying
 * where the synonym points, not as a package that is not there. Stubbing one is #391.
 */
class StubThroughALinkTest {

	@PlsqlPackage("STL_REMOTE_SYN")
	interface Remote {
		BigDecimal answer();
	}

	private static DataSource dataSource;

	private PlsqlMocks mocks;

	@BeforeAll
	static void startDatabase() {
		DataSource pool = TestDatabase.pool();
		TestDatabase.execute(pool,
				"CREATE OR REPLACE SYNONYM stl_remote_syn FOR remote_owner.some_pkg@penitent_no_such_link");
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
	@DisplayName("a stub of a synonym of another database's package: refused saying where it points")
	void stub() {
		Throwable thrown = catchThrowable(() -> {
			Remote mock = mocks.mock(Remote.class);
			when(mock.answer()).thenReturn(BigDecimal.ONE);
		});
		assertThat(thrown).isInstanceOf(PlsqlMappingException.class)
				.hasMessageContaining("STL_REMOTE_SYN is a synonym of REMOTE_OWNER.SOME_PKG in the database of link "
						+ linkAsStored() + ", which Penitent does not follow")
				.hasMessageNotContaining("does not exist");
	}

	/**
	 * PENITENT_NO_SUCH_LINK as the dictionary holds it, named by a synonym without a domain: with the local database's
	 * domain, which Oracle appends, where the global name has one, as {@code ORCLPDB1.LOCALDOMAIN} (#397).
	 */
	private static String linkAsStored() {
		try (java.sql.Connection connection = TestDatabase.pool().getConnection();
				java.sql.Statement statement = connection.createStatement();
				java.sql.ResultSet rows = statement.executeQuery("SELECT GLOBAL_NAME FROM GLOBAL_NAME")) {
			rows.next();
			String global = rows.getString(1);
			int dot = global.indexOf('.');
			return "PENITENT_NO_SUCH_LINK" + (dot < 0 ? "" : global.substring(dot));
		} catch (java.sql.SQLException e) {
			throw new IllegalStateException(e);
		}
	}
}
