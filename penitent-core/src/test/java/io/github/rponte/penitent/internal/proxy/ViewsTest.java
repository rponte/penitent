package io.github.rponte.penitent.internal.proxy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Proxy;

import javax.sql.DataSource;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.rponte.penitent.PlsqlBlock;
import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;

/** Without a database: creating a proxy opens no connection. */
class ViewsTest {

	@PlsqlPackage("ORDERS")
	interface Orders {
		int countOrders();
	}

	interface Arithmetic {
		@PlsqlBlock("begin :result := :a + :b; end;")
		int sum(int a, int b);
	}

	private final DataSource dataSource = (DataSource) Proxy.newProxyInstance(DataSource.class.getClassLoader(),
			new Class<?>[] { DataSource.class }, (proxy, method, args) -> {
				throw new UnsupportedOperationException(method.getName());
			});

	@Test
	@DisplayName("isProxy: a proxy created by the library, of a package or of blocks, is one (#231)")
	void library_proxies() {
		assertThat(Views.isProxy(PlsqlPackages.create(Orders.class, dataSource))).isTrue();
		assertThat(Views.isProxy(PlsqlPackages.create(Arithmetic.class, dataSource))).isTrue();
	}

	@Test
	@DisplayName("isProxy: an object, or a JDK proxy of another library, is not one, and is not touched")
	void other_objects() {
		assertThat(Views.isProxy("text")).isFalse();
		assertThat(Views.isProxy(dataSource)).isFalse();
	}

	@Test
	@DisplayName("isProxy: null is refused, as validate refuses it")
	void null_refused() {
		assertThatThrownBy(() -> Views.isProxy(null)).isInstanceOf(NullPointerException.class);
	}
}
