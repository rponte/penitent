package io.github.rponte.penitent.spring;

import javax.sql.DataSource;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import com.zaxxer.hikari.HikariDataSource;

/**
 * One Oracle for all the test classes of this module, started on first use, with the
 * {@code FIXTURE_SPRING} package and its objects. Testcontainers stops it when the JVM ends, unless it is reused: see {@link OracleUnderTest}.
 */
final class TestDatabase {

	/** Started on first use, as in penitent-core's {@code OracleIntegrationTest}: see {@link OracleUnderTest}. */
	private static OracleUnderTest oracle;

	private static DataSource dataSource;

	private TestDatabase() {
	}

	static synchronized DataSource dataSource() {
		if (dataSource == null) {
			oracle = OracleUnderTest.start(System.getProperty("oracle.database.image",
					"gvenzl/oracle-free:23.26.4-slim-faststart"));
			// a pool, as penitent-core's tests have: a connection per call, as DriverManagerDataSource opens, came
			// faster than the listener counted them as closed, and it refused the next ones with ORA-12516
			HikariDataSource started = new HikariDataSource();
			started.setJdbcUrl(oracle.jdbcUrl());
			started.setUsername(OracleUnderTest.USER);
			started.setPassword(OracleUnderTest.PASSWORD);
			started.setMaximumPoolSize(5);
			createFixtures(new JdbcTemplate(started));
			// without close(), which a test's Spring context would call on a bean of it, closing the pool for the next
			dataSource = new DelegatingDataSource(started);
		}
		return dataSource;
	}

	/** Another DataSource for the same database, for tests that need two of them. */
	static DataSource newDataSource() {
		return new DriverManagerDataSource(oracle.jdbcUrl(), OracleUnderTest.USER, OracleUnderTest.PASSWORD);
	}

	static void delete(int itemId) {
		new JdbcTemplate(dataSource()).update("delete from fixture_spring_item where id = ?", itemId);
	}

	private static void createFixtures(JdbcTemplate jdbc) {
		jdbc.execute("CREATE TABLE FIXTURE_SPRING_ITEM (ID NUMBER PRIMARY KEY)");
		// checked only at the commit, so that a commit fails
		jdbc.execute("CREATE TABLE FIXTURE_SPRING_DEFERRED (ID NUMBER, QTY NUMBER CONSTRAINT FIXTURE_SPRING_POSITIVE"
				+ " CHECK (QTY > 0) DEFERRABLE INITIALLY DEFERRED)");
		jdbc.execute("CREATE TYPE ADDRESS_T AS OBJECT (STREET VARCHAR2(60), NUM NUMBER(6))");
		jdbc.execute("CREATE TYPE NAME_LIST_T AS TABLE OF VARCHAR2(60)");
		jdbc.execute("""
				CREATE OR REPLACE PACKAGE FIXTURE_SPRING AS
					FUNCTION session_id RETURN NUMBER;
					FUNCTION count_items RETURN NUMBER;
					PROCEDURE insert_item(p_id NUMBER);
					PROCEDURE raise_error;
					PROCEDURE sql_invalid;
					PROCEDURE lock_table;
					FUNCTION echo_address(p_value ADDRESS_T) RETURN ADDRESS_T;
					FUNCTION echo_names(p_value NAME_LIST_T) RETURN NAME_LIST_T;
					PROCEDURE insert_and_commit(p_id NUMBER);
					PROCEDURE insert_and_rollback(p_id NUMBER);
				END;
				""");
		jdbc.execute("""
				CREATE OR REPLACE PACKAGE BODY FIXTURE_SPRING AS
					FUNCTION session_id RETURN NUMBER IS BEGIN RETURN SYS_CONTEXT('USERENV', 'SID'); END;
					FUNCTION count_items RETURN NUMBER IS l_total NUMBER;
					BEGIN SELECT COUNT(*) INTO l_total FROM FIXTURE_SPRING_ITEM; RETURN l_total; END;
					PROCEDURE insert_item(p_id NUMBER) IS BEGIN INSERT INTO FIXTURE_SPRING_ITEM VALUES (p_id); END;
					PROCEDURE raise_error IS BEGIN RAISE_APPLICATION_ERROR(-20100, 'rule violated'); END;
					PROCEDURE sql_invalid IS BEGIN EXECUTE IMMEDIATE 'BEGIN does_not_exist; END;'; END;
					PROCEDURE lock_table IS BEGIN LOCK TABLE FIXTURE_SPRING_ITEM IN EXCLUSIVE MODE NOWAIT; END;
					FUNCTION echo_address(p_value ADDRESS_T) RETURN ADDRESS_T IS BEGIN RETURN p_value; END;
					FUNCTION echo_names(p_value NAME_LIST_T) RETURN NAME_LIST_T IS BEGIN RETURN p_value; END;
					PROCEDURE insert_and_commit(p_id NUMBER) IS
					BEGIN INSERT INTO FIXTURE_SPRING_ITEM VALUES (p_id); COMMIT; END;
					PROCEDURE insert_and_rollback(p_id NUMBER) IS
					BEGIN INSERT INTO FIXTURE_SPRING_ITEM VALUES (p_id); ROLLBACK; END;
				END;
				""");
	}
}
