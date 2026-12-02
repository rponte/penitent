package com.example.shop;

import javax.sql.DataSource;

import org.springframework.jdbc.datasource.SimpleDriverDataSource;
import org.testcontainers.oracle.OracleContainer;
import org.testcontainers.utility.MountableFile;

import oracle.jdbc.OracleDriver;

/**
 * The Oracle the demo runs against: Oracle 23ai in a container, started on first use and shared by every test and
 * every Spring context of the run, which Testcontainers stops when the JVM exits.
 *
 * <p>The container creates no user of its own: {@code db/init/01_shop_user.sql} creates {@code SHOP}, with the
 * privileges the README lists, as a DBA would; and {@code db/init/02_carriers_schema.sql} another team's schema,
 * {@code CARRIERS}, with the package example 9 calls through a synonym.
 */
public final class ShopDatabase {

	static final String IMAGE = "gvenzl/oracle-free:23.26.3-slim-faststart";

	/** The schema's user, and its password, which is SYSTEM's too: a database for tests only. */
	static final String USER = "shop";

	private static OracleContainer container;

	private ShopDatabase() {
	}

	/** The container, started the first time it is asked for. */
	static synchronized OracleContainer container() {
		if (container == null) {
			container = new WithoutAppUser(IMAGE)
					.withUsername(USER)
					.withPassword(USER)
					.withCopyFileToContainer(MountableFile.forClasspathResource("db/init/01_shop_user.sql"),
							"/container-entrypoint-initdb.d/01_shop_user.sql")
					.withCopyFileToContainer(MountableFile.forClasspathResource("db/init/02_carriers_schema.sql"),
							"/container-entrypoint-initdb.d/02_carriers_schema.sql");
			container.start();
		}
		return container;
	}

	/** SYSTEM, for what only a DBA may run, as enabling editions on the schema. */
	static DataSource admin() {
		return new SimpleDriverDataSource(new OracleDriver(), container().getJdbcUrl(), "system", USER);
	}

	/**
	 * The image creates the user of {@code APP_USER}, which the Testcontainers module always sets: left out, so that
	 * the init script creates {@code SHOP} with its own grants, and the schema has no other user.
	 */
	private static final class WithoutAppUser extends OracleContainer {

		WithoutAppUser(String image) {
			super(image);
		}

		@Override
		protected void configure() {
			withEnv("ORACLE_PASSWORD", getPassword());
		}
	}
}
