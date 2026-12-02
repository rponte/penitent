package io.github.rponte.penitent.mock.internal;

import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.List;

import io.github.rponte.penitent.PlsqlPackage;
import io.github.rponte.penitent.PlsqlSchema;
import io.github.rponte.penitent.internal.proxy.Views;

/**
 * The interface a mock is made of, from what a test gives: the interface itself; the class of a proxy that implements
 * one, as Penitent's or a framework's around it; or the application's instance of it, found through the wrappers a
 * framework such as Spring puts around it, as {@code PlsqlPackages.validate} finds it.
 */
public final class MockTypes {

	private MockTypes() {
	}

	/** {@code type}, an interface, or the one interface of Penitent that a proxy's class implements. */
	public static Class<?> interfaceOf(Class<?> type) {
		if (type.isInterface()) {
			return type;
		}
		if (!Proxy.isProxyClass(type)) {
			throw new IllegalArgumentException(type.getName() + " is not an interface: mock the interface the"
					+ " application calls, as mocks.mock(Orders.class), or the application's instance of it, as"
					+ " mocks.mock(orders)");
		}
		List<Class<?>> mapped = Arrays.stream(type.getInterfaces()).filter(MockTypes::isMapped).toList();
		if (mapped.size() == 1) {
			return mapped.get(0);
		}
		if (mapped.isEmpty()) {
			throw new IllegalArgumentException(type.getName() + " is a proxy of no interface of Penitent, "
					+ Arrays.toString(Arrays.stream(type.getInterfaces()).map(Class::getName).toArray())
					+ ": mock the interface the application calls, as mocks.mock(Orders.class)");
		}
		throw new IllegalArgumentException(type.getName() + " is a proxy of more than one interface of Penitent, "
				+ mapped.stream().map(Class::getName).toList() + ": mock the one the test stubs, as mocks.mock("
				+ mapped.get(0).getSimpleName() + ".class)");
	}

	/** The interface of Penitent behind {@code instance}, the application's: a proxy, a wrapper of one, or a view. */
	public static Class<?> interfaceOf(Object instance) {
		if (Proxy.isProxyClass(instance.getClass())
				&& Proxy.getInvocationHandler(instance) instanceof MockHandler mock) {
			throw new IllegalArgumentException("the instance is a mock of " + mock.type().getName()
					+ " already, from mocks.mock: stub it as it is");
		}
		try {
			return Views.handlerOf(instance).type();
		} catch (IllegalArgumentException e) {
			throw new IllegalArgumentException(e.getMessage() + ": pass the application's instance of an interface"
					+ " of Penitent, as mocks.mock(orders), or the interface, as mocks.mock(Orders.class)", e);
		}
	}

	private static boolean isMapped(Class<?> type) {
		return type.isAnnotationPresent(PlsqlPackage.class) || type.isAnnotationPresent(PlsqlSchema.class);
	}
}
