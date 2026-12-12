package io.github.rponte.penitent.mock;

import static io.github.rponte.penitent.mock.PlsqlMocks.when;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;

import javax.sql.DataSource;

import org.aopalliance.intercept.MethodInterceptor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlPackages;

/**
 * A mock made from the application's own instance of an interface, or from its class (#252): {@code mocks.mock(bean)}
 * finds the interface behind it, through the wrappers a framework such as Spring puts around it, as
 * {@code PlsqlPackages.validate} does; and {@code mocks.mock(bean.getClass())}, the class of a proxy, takes the one
 * interface of Penitent it implements. Either way, a stub made through the mock answers the application's instance.
 */
class MockFromInstanceTest {

	@PlsqlPackage("FREIGHTS")
	interface Freights {
		BigDecimal calculate(String pOrigin, String pDestination);
	}

	@PlsqlPackage("CHECKOUT")
	interface Checkout {
		BigDecimal total(String pOrigin, String pDestination);
	}

	/** Not an interface of Penitent: neither {@code @PlsqlPackage} nor {@code @PlsqlSchema}. */
	interface Unmapped {
		BigDecimal calculate(String pOrigin, String pDestination);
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
	@DisplayName("mock(instance): the application's proxy, its interface found, and a stub answering it")
	void from_the_instance() {
		// arrange
		Freights mock = mocks.mock(freights);

		// act
		when(mock.calculate("SP", "CE")).thenReturn(new BigDecimal("24.90"));

		// assert
		assertThat(freights.calculate("SP", "CE")).isEqualByComparingTo("24.90");
	}

	@UsesSpring
	@Test
	@DisplayName("mock(instance): a bean that Spring wrapped, as for @Validated, reached through its wrapper")
	void from_a_bean_spring_wrapped() {
		// arrange
		Freights bean = wrappedBySpring(freights);
		Freights mock = mocks.mock(bean);

		// act
		when(mock.calculate("SP", "BA")).thenReturn(new BigDecimal("31.00"));

		// assert
		assertThat(bean.calculate("SP", "BA")).isEqualByComparingTo("31.00");
	}

	@Test
	@DisplayName("mock(instance): a view bound to a connection, the same interface")
	void from_a_view() throws SQLException {
		// arrange
		try (Connection connection = dataSource.getConnection()) {
			Freights view = PlsqlPackages.using(freights, connection);
			Freights mock = mocks.mock(view);

			// act
			when(mock.calculate("SP", "RJ")).thenReturn(new BigDecimal("12.00"));

			// assert
			assertThat(view.calculate("SP", "RJ")).isEqualByComparingTo("12.00");
		}
	}

	@UsesSpring
	@Test
	@DisplayName("mock(class): the class of Penitent's proxy, and of a bean Spring wrapped, take the interface they"
			+ " implement")
	void from_the_class_of_a_proxy() {
		// arrange
		Freights byProxyClass = mocks.mock(freights.getClass());
		Freights byBeanClass = mocks.mock(wrappedBySpring(freights).getClass());

		// act
		when(byProxyClass.calculate("SP", "PE")).thenReturn(new BigDecimal("40.00"));
		when(byBeanClass.calculate("SP", "AL")).thenReturn(new BigDecimal("41.00"));

		// assert
		assertThat(freights.calculate("SP", "PE")).isEqualByComparingTo("40.00");
		assertThat(freights.calculate("SP", "AL")).isEqualByComparingTo("41.00");
	}

	@Test
	@DisplayName("mock(instance) refuses a mock, and an object that is not Penitent's, saying what to pass")
	void refuses_what_is_not_the_applications_instance() {
		// arrange
		Freights mock = mocks.mock(Freights.class);
		Unmapped plain = (pOrigin, pDestination) -> BigDecimal.ONE;

		// act, assert
		assertThatThrownBy(() -> mocks.mock(mock))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessage("the instance is a mock of " + Freights.class.getName()
						+ " already, from mocks.mock: stub it as it is");
		assertThatThrownBy(() -> mocks.mock(plain))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageStartingWith(plain.getClass().getName() + " is not a proxy created by PlsqlPackages, nor a"
						+ " wrapper of one: pass the application's instance of an interface of Penitent, as"
						+ " mocks.mock(orders), or the interface, as mocks.mock(Orders.class)");
	}

	@Test
	@DisplayName("mock(class) refuses a class that is neither an interface nor a proxy of one interface of Penitent")
	void refuses_a_class_it_cannot_take_an_interface_from() {
		// arrange
		Object twoInterfaces = Proxy.newProxyInstance(getClass().getClassLoader(),
				new Class<?>[] { Freights.class, Checkout.class }, (proxy, method, args) -> null);

		// act, assert
		assertThatThrownBy(() -> mocks.mock(BigDecimal.class))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessage("java.math.BigDecimal is not an interface: mock the interface the application calls, as"
						+ " mocks.mock(Orders.class), or the application's instance of it, as mocks.mock(orders)");
		assertThatThrownBy(() -> mocks.mock(twoInterfaces.getClass()))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessage(twoInterfaces.getClass().getName() + " is a proxy of more than one interface of Penitent, ["
						+ Freights.class.getName() + ", " + Checkout.class.getName() + "]: mock the one the test"
						+ " stubs, as mocks.mock(" + Freights.class.getSimpleName() + ".class)");
	}

	/** {@code freights} inside a Spring proxy with advice of its own, as {@code @Validated} or Resilience4j put it. */
	private static Freights wrappedBySpring(Freights freights) {
		return SpringWrapper.wrap(freights);
	}

	/**
	 * Spring's AOP in a class of its own: the interceptor's lambda is a method of the class it is written in, whose
	 * signature names Spring's types, so that this test's class would not load without Spring (see UsesSpring).
	 */
	private static final class SpringWrapper {

		static Freights wrap(Freights freights) {
			ProxyFactory factory = new ProxyFactory(freights);
			factory.addInterface(Freights.class);
			factory.addAdvice((MethodInterceptor) invocation -> invocation.proceed());
			return (Freights) factory.getProxy();
		}
	}
}
